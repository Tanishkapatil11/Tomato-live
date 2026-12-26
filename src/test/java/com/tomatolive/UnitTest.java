package com.tomatolive;

import com.tomatolive.common.ApiException;
import com.tomatolive.common.OrderStatus;
import com.tomatolive.common.PaymentStatus;
import com.tomatolive.order.OrderStateMachine;
import com.tomatolive.payment.WebhookSignatures;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UnitTest {

    private final byte[] body = "{\"id\":\"e1\"}".getBytes();
    private final Instant now = Instant.now();

    @Test
    void onlyLegalTransitionsAreAllowed() {
        assertDoesNotThrow(() -> OrderStateMachine.assertTransition(
                OrderStatus.PLACED, OrderStatus.ACCEPTED, PaymentStatus.SUCCEEDED));
        assertThrows(ApiException.class, () -> OrderStateMachine.assertTransition(
                OrderStatus.PLACED, OrderStatus.ACCEPTED, PaymentStatus.PENDING));
        assertThrows(ApiException.class, () -> OrderStateMachine.assertTransition(
                OrderStatus.PLACED, OrderStatus.READY, PaymentStatus.SUCCEEDED));
    }

    @Test
    void webhookSignatureRejectsTamperingAndOldTimestamps() {
        String good = WebhookSignatures.header("secret", now.getEpochSecond(), body);
        assertDoesNotThrow(() -> WebhookSignatures.verify("secret", good, body, now, 300));
        assertThrows(ApiException.class,
                () -> WebhookSignatures.verify("secret", good, "{}".getBytes(), now, 300));
        assertThrows(ApiException.class,
                () -> WebhookSignatures.verify("secret", good, body, now.plusSeconds(301), 300));
    }
}
