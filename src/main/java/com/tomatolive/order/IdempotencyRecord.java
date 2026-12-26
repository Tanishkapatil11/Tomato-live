package com.tomatolive.order;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.Instant;

@Entity
@Table(name = "idempotency_keys")
public class IdempotencyRecord implements Persistable<IdempotencyKey> {

    // Assigned ids: force an INSERT so a concurrent duplicate fails instead of updating the row.
    @Transient
    private boolean isNew = true;

    @EmbeddedId
    private IdempotencyKey id;
    @Column(nullable = false)
    private java.util.UUID orderId;
    @Column(nullable = false)
    private String requestHash;
    @Column(nullable = false, columnDefinition = "text")
    private String responseJson;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    public IdempotencyKey getId() { return id; }
    public void setId(IdempotencyKey id) { this.id = id; }
    public java.util.UUID getOrderId() { return orderId; }
    public void setOrderId(java.util.UUID orderId) { this.orderId = orderId; }
    public String getRequestHash() { return requestHash; }
    public void setRequestHash(String requestHash) { this.requestHash = requestHash; }
    public String getResponseJson() { return responseJson; }
    public void setResponseJson(String responseJson) { this.responseJson = responseJson; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    @Override
    public boolean isNew() { return isNew; }

    @PostLoad
    @PostPersist
    void markStored() { isNew = false; }
}
