package com.tomatolive.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tomatolive.common.AuthPrincipal;
import com.tomatolive.order.OrderDtos;
import com.tomatolive.order.OrderService;
import com.tomatolive.tracking.TrackingService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;

/*
 * The tools take no arguments: they are bound to one order that the caller has
 * already been allowed to see, so the model cannot read anyone else's data.
 */
@Service
public class SupportService {

    private static final String SYSTEM = "You are delivery support. Call tools to get facts. "
            + "State only facts returned by tools. If a fact is missing, say you do not have it. Be brief.";

    private final OrderService orders;
    private final TrackingService tracking;
    private final ObjectMapper json;
    private final String apiKey;
    private final String model;
    private final RestClient http;

    public SupportService(OrderService orders, TrackingService tracking, ObjectMapper json,
                          @Value("${support.api-key:}") String apiKey,
                          @Value("${support.model}") String model) {
        this.orders = orders;
        this.tracking = tracking;
        this.json = json;
        this.apiKey = apiKey;
        this.model = model;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.http = RestClient.builder().requestFactory(factory).baseUrl("https://api.anthropic.com").build();
    }

    public Map<String, Object> ask(AuthPrincipal principal, UUID orderId, String question) {
        OrderDtos.OrderView order = orders.get(principal, orderId); // ownership check
        String reason = DelayClassifier.classify(orders.require(orderId), Instant.now());
        Map<String, Supplier<Object>> tools = new LinkedHashMap<>();
        tools.put("getOrderStatus", () -> Map.of("status", order.status(), "payment", order.paymentStatus()));
        tools.put("getRiderLocation", () -> tracking.snapshot(orderId));
        tools.put("getOrderTimeline", order::timeline);
        tools.put("classifyDeliveryDelay", () -> Map.of("reason", reason));

        List<String> used = new ArrayList<>();
        String answer = null;
        if (!apiKey.isBlank()) {
            try {
                answer = askModel(question, tools, used);
            } catch (RuntimeException | java.io.IOException unavailable) {
                used.clear(); // fall back to the rules below
            }
        }
        String source = "llm";
        if (answer == null) {
            source = "rules";
            answer = rules(tools, used);
        }
        return Map.of("order_id", orderId, "answer", answer, "status", order.status(),
                "delay_reason", reason, "tools_used", used, "source", source);
    }

    private String rules(Map<String, Supplier<Object>> tools, List<String> used) {
        Map<?, ?> status = (Map<?, ?>) call("getOrderStatus", tools, used);
        Map<?, ?> rider = (Map<?, ?>) call("getRiderLocation", tools, used);
        Map<?, ?> delay = (Map<?, ?>) call("classifyDeliveryDelay", tools, used);
        StringBuilder text = new StringBuilder("Your order is " + status.get("status") + ".");
        if (rider.get("rider_lat") != null) {
            text.append(" Your rider is at ").append(rider.get("rider_lat")).append(", ")
                    .append(rider.get("rider_lng")).append('.');
        } else {
            text.append(" There is no live rider location right now.");
        }
        if (rider.get("eta_seconds") != null) {
            long minutes = (((Number) rider.get("eta_seconds")).longValue() + 59) / 60;
            text.append(" Estimated arrival in about ").append(minutes).append(" minutes.");
        }
        text.append(" ").append(switch ((String) delay.get("reason")) {
            case "PAYMENT" -> "We are waiting for your payment to succeed.";
            case "KITCHEN" -> "The restaurant is taking longer than usual.";
            case "NO_RIDER" -> "We are still looking for a free rider.";
            case "RIDER_TRAVEL" -> "The rider's trip is taking longer than usual.";
            default -> "No delay is detected.";
        });
        return text.toString();
    }

    private Object call(String name, Map<String, Supplier<Object>> tools, List<String> used) {
        used.add(name);
        return tools.get(name).get();
    }

    private String askModel(String question, Map<String, Supplier<Object>> tools, List<String> used)
            throws java.io.IOException {
        ObjectNode request = json.createObjectNode().put("model", model).put("max_tokens", 500).put("system", SYSTEM);
        ArrayNode definitions = request.putArray("tools");
        for (String name : tools.keySet()) {
            ObjectNode tool = definitions.addObject().put("name", name)
                    .put("description", name + " for the customer's order");
            tool.putObject("input_schema").put("type", "object").putObject("properties");
        }
        ArrayNode messages = request.putArray("messages");
        messages.addObject().put("role", "user").put("content", question);

        for (int turn = 0; turn < 4; turn++) {
            byte[] response = http.post().uri("/v1/messages")
                    .header("x-api-key", apiKey).header("anthropic-version", "2023-06-01")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json.writeValueAsBytes(request))
                    .retrieve().body(byte[].class);
            JsonNode reply = json.readTree(response);
            if (!"tool_use".equals(reply.path("stop_reason").asText())) {
                for (JsonNode block : reply.path("content")) {
                    // An answer given without calling any tool is not grounded, so it is rejected.
                    if ("text".equals(block.path("type").asText()) && !used.isEmpty()) {
                        return block.path("text").asText();
                    }
                }
                return null;
            }
            messages.addObject().put("role", "assistant").set("content", reply.path("content"));
            ArrayNode results = messages.addObject().put("role", "user").putArray("content");
            for (JsonNode block : reply.path("content")) {
                if ("tool_use".equals(block.path("type").asText())) {
                    String name = block.path("name").asText();
                    String result = tools.containsKey(name)
                            ? json.writeValueAsString(call(name, tools, used)) : "unknown tool";
                    results.addObject().put("type", "tool_result")
                            .put("tool_use_id", block.path("id").asText()).put("content", result);
                }
            }
        }
        return null;
    }
}
