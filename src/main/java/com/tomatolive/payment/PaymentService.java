package com.tomatolive.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.common.ApiException;
import com.tomatolive.common.Hashes;
import com.tomatolive.common.PaymentStatus;
import com.tomatolive.config.AppProperties;
import com.tomatolive.order.CustomerOrder;
import com.tomatolive.order.OrderRepository;
import com.tomatolive.order.OrderService;
import com.tomatolive.tracking.TrackingService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;

@Service
public class PaymentService {

    private final AppProperties properties;
    private final ObjectMapper json;
    private final OrderRepository orders;
    private final PaymentRepository payments;
    private final WebhookEventRepository events;
    private final OrderService orderService;
    private final TrackingService tracking;
    private final TransactionTemplate transactions;

    public PaymentService(AppProperties properties, ObjectMapper json, OrderRepository orders,
                          PaymentRepository payments, WebhookEventRepository events, OrderService orderService,
                          TrackingService tracking,
                          TransactionTemplate transactions) {
        this.properties = properties;
        this.json = json;
        this.orders = orders;
        this.payments = payments;
        this.events = events;
        this.orderService = orderService;
        this.tracking = tracking;
        this.transactions = transactions;
    }

    public void receive(String signature, byte[] body) {
        WebhookSignatures.verify(properties.webhookSecret(), signature, body, Instant.now(),
                properties.webhookToleranceSeconds());
        try {
            transactions.executeWithoutResult(status -> apply(body));
        } catch (DataIntegrityViolationException concurrentDuplicate) {
            transactions.executeWithoutResult(status -> apply(body));
        }
    }

    private void apply(byte[] body) {
        JsonNode event;
        try {
            event = json.readTree(body);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid payment event");
        }
        String eventId = event.path("id").asText("");
        String type = event.path("type").asText("");
        JsonNode amount = event.path("data").path("amount");
        String orderText = event.path("data").path("order_id").asText("");
        if (eventId.isBlank() || eventId.length() > 150 || !amount.isIntegralNumber() || !amount.canConvertToLong()
                || !(type.equals("payment.succeeded") || type.equals("payment.failed"))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid payment data");
        }
        UUID orderId;
        try {
            orderId = UUID.fromString(orderText);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid payment event");
        }
        String hash = Hashes.sha256(body);
        var existing = events.findById(eventId);
        if (existing.isPresent()) {
            if (!existing.get().getPayloadHash().equals(hash)) {
                throw new ApiException(HttpStatus.CONFLICT, "Event identifier reused");
            }
            return;
        }
        CustomerOrder order = orders.lockById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Unknown order"));
        if (order.getTotalPaise() != amount.longValue()) {
            throw new ApiException(HttpStatus.CONFLICT, "Payment amount mismatch");
        }
        WebhookEvent stored = new WebhookEvent();
        stored.setId(eventId);
        stored.setOrderId(orderId);
        stored.setPayloadHash(hash);
        stored.setEventType(type);
        stored.setCreatedAt(Instant.now());
        events.saveAndFlush(stored);
        Payment payment = payments.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Unknown order"));
        if (type.equals("payment.succeeded")) {
            payment.setStatus(PaymentStatus.SUCCEEDED);
            order.setPaymentStatus(PaymentStatus.SUCCEEDED);
            orderService.addEvent(orderId, "PAYMENT_SUCCEEDED", "Mock payment succeeded");
        } else if (payment.getStatus() != PaymentStatus.SUCCEEDED) {
            payment.setStatus(PaymentStatus.FAILED);
            order.setPaymentStatus(PaymentStatus.FAILED);
            orderService.addEvent(orderId, "PAYMENT_FAILED", "Mock payment failed");
        }
        payment.setEventId(eventId);
        payment.setUpdatedAt(Instant.now());
        order.setUpdatedAt(Instant.now());
        tracking.publishAfterCommit(orderId);
    }
}
