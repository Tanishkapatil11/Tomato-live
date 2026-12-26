package com.tomatolive.order;

import com.tomatolive.common.OrderStatus;
import com.tomatolive.common.PaymentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "orders")
public class CustomerOrder {

    @Id
    private UUID id;
    @Column(nullable = false)
    private UUID customerId;
    @Column(nullable = false)
    private UUID restaurantId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentStatus paymentStatus;
    @Column(nullable = false)
    private int subtotalPaise;
    @Column(nullable = false)
    private int taxPaise;
    @Column(nullable = false)
    private int deliveryFeePaise;
    @Column(nullable = false)
    private int totalPaise;
    @Column(nullable = false)
    private String destAddress;
    @Column(nullable = false)
    private double destLat;
    @Column(nullable = false)
    private double destLng;
    private UUID riderId;
    private UUID routeId;
    private Integer dropSequence;
    private UUID evalBatchId;
    private Instant dispatchNotBefore;
    private Instant acceptedAt;
    private Instant readyAt;
    private Instant pickedUpAt;
    private Instant deliveredAt;
    private Instant cancelledAt;
    private String cancelReason;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();
    @Column(nullable = false)
    private Instant updatedAt = Instant.now();

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getCustomerId() { return customerId; }
    public void setCustomerId(UUID customerId) { this.customerId = customerId; }
    public UUID getRestaurantId() { return restaurantId; }
    public void setRestaurantId(UUID restaurantId) { this.restaurantId = restaurantId; }
    public OrderStatus getStatus() { return status; }
    public void setStatus(OrderStatus status) { this.status = status; }
    public PaymentStatus getPaymentStatus() { return paymentStatus; }
    public void setPaymentStatus(PaymentStatus paymentStatus) { this.paymentStatus = paymentStatus; }
    public int getSubtotalPaise() { return subtotalPaise; }
    public void setSubtotalPaise(int subtotalPaise) { this.subtotalPaise = subtotalPaise; }
    public int getTaxPaise() { return taxPaise; }
    public void setTaxPaise(int taxPaise) { this.taxPaise = taxPaise; }
    public int getDeliveryFeePaise() { return deliveryFeePaise; }
    public void setDeliveryFeePaise(int deliveryFeePaise) { this.deliveryFeePaise = deliveryFeePaise; }
    public int getTotalPaise() { return totalPaise; }
    public void setTotalPaise(int totalPaise) { this.totalPaise = totalPaise; }
    public String getDestAddress() { return destAddress; }
    public void setDestAddress(String destAddress) { this.destAddress = destAddress; }
    public double getDestLat() { return destLat; }
    public void setDestLat(double destLat) { this.destLat = destLat; }
    public double getDestLng() { return destLng; }
    public void setDestLng(double destLng) { this.destLng = destLng; }
    public UUID getRiderId() { return riderId; }
    public void setRiderId(UUID riderId) { this.riderId = riderId; }
    public UUID getRouteId() { return routeId; }
    public void setRouteId(UUID routeId) { this.routeId = routeId; }
    public Integer getDropSequence() { return dropSequence; }
    public void setDropSequence(Integer dropSequence) { this.dropSequence = dropSequence; }
    public UUID getEvalBatchId() { return evalBatchId; }
    public void setEvalBatchId(UUID evalBatchId) { this.evalBatchId = evalBatchId; }
    public Instant getDispatchNotBefore() { return dispatchNotBefore; }
    public void setDispatchNotBefore(Instant dispatchNotBefore) { this.dispatchNotBefore = dispatchNotBefore; }
    public Instant getAcceptedAt() { return acceptedAt; }
    public void setAcceptedAt(Instant acceptedAt) { this.acceptedAt = acceptedAt; }
    public Instant getReadyAt() { return readyAt; }
    public void setReadyAt(Instant readyAt) { this.readyAt = readyAt; }
    public Instant getPickedUpAt() { return pickedUpAt; }
    public void setPickedUpAt(Instant pickedUpAt) { this.pickedUpAt = pickedUpAt; }
    public Instant getDeliveredAt() { return deliveredAt; }
    public void setDeliveredAt(Instant deliveredAt) { this.deliveredAt = deliveredAt; }
    public Instant getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(Instant cancelledAt) { this.cancelledAt = cancelledAt; }
    public String getCancelReason() { return cancelReason; }
    public void setCancelReason(String cancelReason) { this.cancelReason = cancelReason; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
