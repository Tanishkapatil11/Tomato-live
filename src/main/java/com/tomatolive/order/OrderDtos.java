package com.tomatolive.order;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.tomatolive.common.OrderStatus;
import com.tomatolive.common.PaymentStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class OrderDtos {
    private OrderDtos() {}

    public record CreateItem(@NotNull UUID itemId, @Min(1) int quantity) {}

    public record Destination(@NotBlank String address, @JsonAlias("lat") double latitude,
                              @JsonAlias({"lng", "lon"}) double longitude) {}

    public record CreateOrderRequest(
            @NotNull UUID restaurantId,
            @NotEmpty @Valid List<CreateItem> items,
            @NotNull @Valid Destination destination
    ) {}

    public record StatusRequest(@NotNull OrderStatus status, String reason) {}

    public record Line(UUID itemId, String name, int quantity, int unitPrice) {}

    public record TimelineEvent(String status, String note, Instant createdAt) {}

    public record OrderView(
            UUID id,
            OrderStatus status,
            PaymentStatus paymentStatus,
            int total,
            int subtotal,
            int tax,
            int deliveryFee,
            String currency,
            UUID customerId,
            UUID restaurantId,
            UUID riderId,
            Destination destination,
            List<Line> items,
            List<TimelineEvent> timeline,
            Instant createdAt,
            Instant updatedAt
    ) {}
}
