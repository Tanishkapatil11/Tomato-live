package com.tomatolive;

import com.fasterxml.jackson.databind.JsonNode;
import com.tomatolive.payment.WebhookSignatures;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DispatchRaceIT {

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3.13-alpine");
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static {
        POSTGRES.start();
        RABBIT.start();
        REDIS.start();
    }

    @DynamicPropertySource
    static void containers(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.rabbitmq.host", RABBIT::getHost);
        registry.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
        registry.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        registry.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("tomato.jwt-secret", () -> "integration-test-secret-at-least-32-bytes");
        registry.add("tomato.eval-mode", () -> "true");
    }

    @Autowired
    TestRestTemplate http;
    @Autowired
    JdbcTemplate jdbc;

    record Actors(String riderId, String rider, String restaurantId, String restaurant, String customer) {
    }

    @Test
    void parallelAcceptsNeverExceedCapacity() {
        Actors a = actors(1);
        String first = readyOrder(a);
        String second = readyOrder(a);
        String offerOne = awaitOffer(a);
        // Only one offer is made at capacity 1. Force a second one to attack the accept path itself.
        String other = offerOne.split(":")[1].equals(first) ? second : first;
        UUID offerTwo = UUID.randomUUID();
        jdbc.update("insert into offers (id, order_id, rider_id, status, expires_at) "
                        + "values (?, ?::uuid, ?::uuid, 'PENDING', now() + interval '30 seconds')",
                offerTwo, other, a.riderId());

        var x = CompletableFuture.supplyAsync(() -> accept(a, offerOne.split(":")[0]));
        var y = CompletableFuture.supplyAsync(() -> accept(a, offerTwo.toString()));

        List<Integer> codes = new ArrayList<>(List.of(x.join(), y.join()));
        Collections.sort(codes);
        assertEquals(List.of(200, 409), codes);
        assertEquals(1, jdbc.queryForObject(
                "select active_deliveries from riders where id = ?::uuid", Integer.class, a.riderId()));
    }

    @Test
    void lateAcceptIsRejected() {
        Actors a = actors(1);
        readyOrder(a);
        String offer = awaitOffer(a).split(":")[0];
        jdbc.update("update offers set expires_at = now() - interval '1 second' where id = ?::uuid", offer);
        assertEquals(409, accept(a, offer));
    }

    @Test
    void sameKeyInParallelCreatesOneOrder() {
        Actors a = actors(1);
        String key = UUID.randomUUID().toString();
        Map<String, Object> body = orderBody(a);
        var x = CompletableFuture.supplyAsync(() -> post("/api/orders", a.customer(), key, body));
        var y = CompletableFuture.supplyAsync(() -> post("/api/orders", a.customer(), key, body));
        assertEquals(x.join().getBody().get("id"), y.join().getBody().get("id"));
    }

    @Test
    void forgedWebhookIsRejectedAndReplayHasNoEffect() {
        Actors a = actors(1);
        JsonNode order = post("/api/orders", a.customer(), UUID.randomUUID().toString(), orderBody(a)).getBody();
        String orderId = order.get("id").asText();
        byte[] body = paymentBody(orderId, order.get("total").asInt());
        assertEquals(401, webhook(body, "t=" + Instant.now().getEpochSecond() + ",v1=" + "0".repeat(64)));
        String good = WebhookSignatures.header("whsec_aiopen_r2_test", Instant.now().getEpochSecond(), body);
        assertEquals(200, webhook(body, good));
        assertEquals(200, webhook(body, good));
        assertEquals(1, jdbc.queryForObject("select count(*) from order_events "
                + "where order_id = ?::uuid and status = 'PAYMENT_SUCCEEDED'", Integer.class, orderId));
    }

    private Actors actors(int capacity) {
        // Each test uses its own area of the map, so riders from other tests are out of range.
        double lat = Math.random() * 60;
        JsonNode body = post("/api/eval/actors", null, null, Map.of("riders", 1, "restaurants", 1,
                "customers", 1, "near", Map.of("lat", lat, "lng", 73.8), "rider_capacity", capacity)).getBody();
        JsonNode rider = body.get("riders").get(0);
        JsonNode restaurant = body.get("restaurants").get(0);
        Actors a = new Actors(rider.get("id").asText(), rider.get("token").asText(),
                restaurant.get("id").asText(), restaurant.get("token").asText(),
                body.get("customers").get(0).get("token").asText());
        post("/api/riders/" + a.riderId() + "/location", a.rider(), null, Map.of("lat", lat, "lng", 73.8));
        return a;
    }

    private Map<String, Object> orderBody(Actors a) {
        String item = get("/api/restaurants/" + a.restaurantId() + "/menu", a.customer())
                .get("items").get(0).get("id").asText();
        return Map.of("restaurant_id", a.restaurantId(),
                "items", List.of(Map.of("item_id", item, "quantity", 1)),
                "destination", Map.of("address", "Test street", "lat", 18.5, "lng", 73.8));
    }

    private String readyOrder(Actors a) {
        JsonNode order = post("/api/orders", a.customer(), UUID.randomUUID().toString(), orderBody(a)).getBody();
        String id = order.get("id").asText();
        byte[] body = paymentBody(id, order.get("total").asInt());
        webhook(body, WebhookSignatures.header("whsec_aiopen_r2_test", Instant.now().getEpochSecond(), body));
        for (String status : List.of("ACCEPTED", "READY")) {
            post("/api/orders/" + id + "/status", a.restaurant(), null, Map.of("status", status));
        }
        return id;
    }

    /** Returns "offerId:orderId". */
    private String awaitOffer(Actors a) {
        for (int i = 0; i < 100; i++) {
            JsonNode offers = get("/api/riders/" + a.riderId() + "/offers", a.rider()).get("offers");
            if (!offers.isEmpty()) {
                return offers.get(0).get("offer_id").asText() + ":" + offers.get(0).get("order_id").asText();
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
        return fail("no offer within 10 seconds");
    }

    private int accept(Actors a, String offerId) {
        return post("/api/riders/" + a.riderId() + "/offers/" + offerId + "/accept", a.rider(), null, Map.of())
                .getStatusCode().value();
    }

    private byte[] paymentBody(String orderId, int amount) {
        return ("{\"id\":\"" + UUID.randomUUID() + "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\""
                + orderId + "\",\"amount\":" + amount + "}}").getBytes();
    }

    private int webhook(byte[] body, String signature) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Signature", signature);
        return http.exchange("/api/payments/webhook", HttpMethod.POST, new HttpEntity<>(body, headers),
                JsonNode.class).getStatusCode().value();
    }

    private ResponseEntity<JsonNode> post(String path, String token, String key, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            headers.setBearerAuth(token);
        }
        if (key != null) {
            headers.set("Idempotency-Key", key);
        }
        return http.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers), JsonNode.class);
    }

    private JsonNode get(String path, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class).getBody();
    }
}
