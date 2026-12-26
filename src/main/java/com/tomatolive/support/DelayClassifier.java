package com.tomatolive.support;

import com.tomatolive.common.PaymentStatus;
import com.tomatolive.order.CustomerOrder;

import java.time.Duration;
import java.time.Instant;

/** Fixed rules, so the same order always gets the same reason. */
public final class DelayClassifier {

    private DelayClassifier() {
    }

    public static String classify(CustomerOrder order, Instant now) {
        return switch (order.getStatus()) {
            case DELIVERED, CANCELLED -> "ON_TIME";
            case PLACED -> order.getPaymentStatus() != PaymentStatus.SUCCEEDED ? "PAYMENT"
                    : older(order.getCreatedAt(), now, 5) ? "KITCHEN" : "ON_TIME";
            case ACCEPTED -> older(order.getAcceptedAt(), now, 20) ? "KITCHEN" : "ON_TIME";
            case READY -> order.getRiderId() == null
                    ? (older(order.getReadyAt(), now, 2) ? "NO_RIDER" : "ON_TIME")
                    : (older(order.getReadyAt(), now, 15) ? "RIDER_TRAVEL" : "ON_TIME");
            case PICKED_UP -> older(order.getPickedUpAt(), now, 30) ? "RIDER_TRAVEL" : "ON_TIME";
        };
    }

    private static boolean older(Instant since, Instant now, int minutes) {
        return since != null && Duration.between(since, now).toMinutes() >= minutes;
    }
}
