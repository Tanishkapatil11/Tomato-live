package com.tomatolive.order;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.UUID;

@Embeddable
public class IdempotencyKey implements Serializable {

    @Column(nullable = false)
    private UUID customerId;
    @Column(nullable = false, length = 128)
    private String requestKey;

    public IdempotencyKey() {
    }

    public IdempotencyKey(UUID customerId, String requestKey) {
        this.customerId = customerId;
        this.requestKey = requestKey;
    }

    public UUID getCustomerId() { return customerId; }
    public void setCustomerId(UUID customerId) { this.customerId = customerId; }
    public String getRequestKey() { return requestKey; }
    public void setRequestKey(String requestKey) { this.requestKey = requestKey; }
}
