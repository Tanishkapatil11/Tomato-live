package com.tomatolive.order;

import com.tomatolive.common.ApiException;
import com.tomatolive.common.OrderStatus;
import com.tomatolive.common.PaymentStatus;
import org.springframework.http.HttpStatus;

public final class OrderStateMachine {

    private OrderStateMachine() {
    }

    public static void assertTransition(OrderStatus current, OrderStatus target, PaymentStatus payment) {
        if (target == OrderStatus.ACCEPTED && current == OrderStatus.PLACED && payment != PaymentStatus.SUCCEEDED) {
            throw new ApiException(HttpStatus.CONFLICT, "Payment has not succeeded");
        }
        boolean allowed = switch (target) {
            case ACCEPTED -> current == OrderStatus.PLACED && payment == PaymentStatus.SUCCEEDED;
            case READY -> current == OrderStatus.ACCEPTED;
            case PICKED_UP -> current == OrderStatus.READY;
            case DELIVERED -> current == OrderStatus.PICKED_UP;
            case CANCELLED -> current == OrderStatus.PLACED;
            case PLACED -> false;
        };
        if (!allowed) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Cannot move an order from " + current + " to " + target);
        }
    }
}
