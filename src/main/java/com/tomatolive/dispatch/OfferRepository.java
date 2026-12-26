package com.tomatolive.dispatch;

import com.tomatolive.common.OfferStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface OfferRepository extends JpaRepository<Offer, UUID> {

    boolean existsByOrderIdAndStatus(UUID orderId, OfferStatus status);

    long countByRiderIdAndStatus(UUID riderId, OfferStatus status);

    List<Offer> findByRiderIdAndStatusAndExpiresAtAfter(UUID riderId, OfferStatus status, Instant now);

    List<Offer> findByStatusAndExpiresAtBefore(OfferStatus status, Instant now);

    @Query("select o.riderId from Offer o where o.orderId = :orderId")
    Set<UUID> ridersAlreadyOffered(@Param("orderId") UUID orderId);

    /** Returns only the order id, so no stale Offer is cached before the order lock is taken. */
    @Query("select o.orderId from Offer o where o.id = :id and o.riderId = :riderId")
    Optional<UUID> findOrderId(@Param("id") UUID id, @Param("riderId") UUID riderId);
}
