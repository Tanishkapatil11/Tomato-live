import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Load test: 100 riders, 300 orders over 2 minutes. Run: java simulator/Simulator.java http://localhost:8080 */
public class Simulator {

    static final double LAT = 18.52, LNG = 73.85;
    static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    static String base;
    static final Map<String, Instant> readyAt = new ConcurrentHashMap<>();
    static final Map<String, Set<String>> winners = new ConcurrentHashMap<>();
    static final Queue<Long> dispatchMillis = new ConcurrentLinkedQueue<>();
    static final AtomicInteger capacityViolations = new AtomicInteger(), errors = new AtomicInteger(),
            delivered = new AtomicInteger();

    record Actor(String id, String token) {}

    public static void main(String[] args) throws Exception {
        base = args.length > 0 ? args[0] : "http://localhost:8080";
        String body = call("POST", "/api/eval/actors", null, null,
                "{\"riders\":100,\"restaurants\":10,\"customers\":50,\"near\":{\"lat\":" + LAT
                        + ",\"lng\":" + LNG + "},\"rider_capacity\":2}", null).body();
        List<Actor> riders = actors(body, "riders"), restaurants = actors(body, "restaurants"),
                customers = actors(body, "customers");
        Map<String, String> menu = new HashMap<>();
        for (Actor r : restaurants) {
            menu.put(r.id(), field(call("GET", "/api/restaurants/" + r.id() + "/menu",
                    customers.get(0).token(), null, null, null).body(), "id"));
        }

        var pool = Executors.newVirtualThreadPerTaskExecutor();
        for (Actor rider : riders) {
            pool.submit(() -> ride(rider));
        }
        Thread.sleep(2000);
        for (int i = 0; i < 300; i++) {
            Actor restaurant = restaurants.get(i % restaurants.size());
            Actor customer = customers.get(i % customers.size());
            pool.submit(() -> order(restaurant, customer, menu.get(restaurant.id())));
            Thread.sleep(400);
        }
        Instant deadline = Instant.now().plusSeconds(180);
        while (delivered.get() < 300 && Instant.now().isBefore(deadline)) {
            Thread.sleep(1000);
        }

        List<Long> times = new ArrayList<>(dispatchMillis);
        Collections.sort(times);
        System.out.println("Orders delivered:    " + delivered.get() + " / 300");
        System.out.println("Double assignments:  " + winners.values().stream().filter(s -> s.size() > 1).count());
        System.out.println("Capacity violations: " + capacityViolations.get());
        System.out.println("Failed requests:     " + errors.get());
        if (!times.isEmpty()) {
            System.out.println("READY to accepted:   p50 " + times.get(times.size() / 2)
                    + " ms, p95 " + times.get((int) (times.size() * 0.95)) + " ms");
        }
        System.exit(0);
    }

    static void order(Actor restaurant, Actor customer, String item) {
        try {
            String order = call("POST", "/api/orders", customer.token(), UUID.randomUUID().toString(),
                    "{\"restaurant_id\":\"" + restaurant.id() + "\",\"items\":[{\"item_id\":\"" + item
                            + "\",\"quantity\":1}],\"destination\":{\"address\":\"Sim\",\"lat\":" + (LAT + 0.01)
                            + ",\"lng\":" + LNG + "}}", null).body();
            String id = field(order, "id");
            String payment = "{\"id\":\"" + UUID.randomUUID() + "\",\"type\":\"payment.succeeded\",\"data\":"
                    + "{\"order_id\":\"" + id + "\",\"amount\":" + field(order, "total") + "}}";
            call("POST", "/api/payments/webhook", null, null, payment, sign(payment));
            status(id, restaurant.token(), "ACCEPTED");
            readyAt.put(id, Instant.now());
            status(id, restaurant.token(), "READY");
        } catch (Exception e) {
            errors.incrementAndGet();
        }
    }

    static void ride(Actor rider) {
        AtomicInteger carrying = new AtomicInteger();
        String path = "/api/riders/" + rider.id();
        var pattern = Pattern.compile("\"offer_id\":\"([^\"]+)\",\"order_id\":\"([^\"]+)\"|"
                + "\"order_id\":\"([^\"]+)\",\"offer_id\":\"([^\"]+)\"");
        for (int tick = 0; ; tick++) {
            try {
                if (tick % 5 == 0) {
                    call("POST", path + "/location", rider.token(), null,
                            "{\"lat\":" + (LAT + Math.random() / 200) + ",\"lng\":" + (LNG + Math.random() / 200) + "}", null);
                }
                var match = pattern.matcher(call("GET", path + "/offers", rider.token(), null, null, null).body());
                while (match.find()) {
                    String offer = match.group(1) != null ? match.group(1) : match.group(4);
                    String order = match.group(2) != null ? match.group(2) : match.group(3);
                    var result = call("POST", path + "/offers/" + offer + "/accept", rider.token(), null, "{}", null);
                    if (result.statusCode() == 200) {
                        winners.computeIfAbsent(order, k -> ConcurrentHashMap.newKeySet()).add(rider.id());
                        dispatchMillis.add(Duration.between(readyAt.get(order), Instant.now()).toMillis());
                        if (carrying.incrementAndGet() > 2) {
                            capacityViolations.incrementAndGet();
                        }
                        CompletableFuture.delayedExecutor(5, TimeUnit.SECONDS)
                                .execute(() -> deliver(order, rider, carrying));
                    }
                }
                Thread.sleep(1000);
            } catch (Exception e) {
                errors.incrementAndGet();
            }
        }
    }

    static void deliver(String order, Actor rider, AtomicInteger carrying) {
        try {
            status(order, rider.token(), "PICKED_UP");
            carrying.decrementAndGet(); // before the call: the server frees the slot during it
            status(order, rider.token(), "DELIVERED");
            delivered.incrementAndGet();
        } catch (Exception e) {
            errors.incrementAndGet();
        }
    }

    static void status(String order, String token, String status) throws Exception {
        var result = call("POST", "/api/orders/" + order + "/status", token, null,
                "{\"status\":\"" + status + "\"}", null);
        if (result.statusCode() != 200) {
            throw new IllegalStateException(result.body());
        }
    }

    static HttpResponse<String> call(String method, String path, String token, String key, String body,
                                     String signature) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) request.header("Authorization", "Bearer " + token);
        if (key != null) request.header("Idempotency-Key", key);
        if (signature != null) request.header("X-Signature", signature);
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    static String sign(String body) throws Exception {
        long t = Instant.now().getEpochSecond();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("whsec_aiopen_r2_test".getBytes(), "HmacSHA256"));
        return "t=" + t + ",v1=" + HexFormat.of().formatHex(mac.doFinal((t + "." + body).getBytes()));
    }

    static String field(String json, String name) {
        var m = Pattern.compile("\"" + name + "\":\"?([^\",}\\]]+)").matcher(json);
        if (!m.find()) throw new IllegalStateException("no " + name + " in " + json);
        return m.group(1);
    }

    static List<Actor> actors(String json, String key) {
        var array = Pattern.compile("\"" + key + "\":\\[(.*?)]").matcher(json);
        if (!array.find()) throw new IllegalStateException(json);
        List<Actor> list = new ArrayList<>();
        var object = Pattern.compile("\\{[^}]*}").matcher(array.group(1));
        while (object.find()) {
            list.add(new Actor(field(object.group(), "id"), field(object.group(), "token")));
        }
        return list;
    }
}
