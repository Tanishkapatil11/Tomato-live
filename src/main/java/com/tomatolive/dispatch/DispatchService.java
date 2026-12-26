package com.tomatolive.dispatch;

import com.tomatolive.common.ApiException;
import com.tomatolive.common.OfferStatus;
import com.tomatolive.common.OrderStatus;
import com.tomatolive.config.AppProperties;
import com.tomatolive.order.CustomerOrder;
import com.tomatolive.order.OrderRepository;
import com.tomatolive.order.OrderService;
import com.tomatolive.restaurant.Restaurant;
import com.tomatolive.restaurant.RestaurantRepository;
import com.tomatolive.rider.NearbyRider;
import com.tomatolive.rider.RiderLocationStore;
import com.tomatolive.rider.RiderProfile;
import com.tomatolive.rider.RiderRepository;
import com.tomatolive.tracking.TrackingService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/*
 * Why double assignment cannot happen:
 *  1. Every change to an order's offers happens while holding that order's row lock.
 *  2. Rider capacity is checked while holding the rider's row lock.
 *  3. The database backs this up: assignments.order_id is a primary key and
 *     riders has CHECK (active_deliveries <= capacity).
 * Lock order is always order then rider. dispatch() never waits for a rider lock
 * (SKIP LOCKED), so it cannot take part in a deadlock.
 */
@Service
public class DispatchService {

    private final OrderRepository orders;
    private final OrderService orderService;
    private final RestaurantRepository restaurants;
    private final RiderRepository riders;
    private final OfferRepository offers;
    private final OutboxRepository outbox;
    private final RiderLocationStore locations;
    private final TrackingService tracking;
    private final AppProperties properties;
    private final JdbcTemplate jdbc;

    public DispatchService(OrderRepository orders, OrderService orderService, RestaurantRepository restaurants,
                           RiderRepository riders, OfferRepository offers, OutboxRepository outbox,
                           RiderLocationStore locations, TrackingService tracking, AppProperties properties,
                           JdbcTemplate jdbc) {
        this.orders = orders;
        this.orderService = orderService;
        this.restaurants = restaurants;
        this.riders = riders;
        this.offers = offers;
        this.outbox = outbox;
        this.locations = locations;
        this.tracking = tracking;
        this.properties = properties;
        this.jdbc = jdbc;
    }

    /** Offers one READY order to the nearest rider with room. Safe to run twice for the same order. */
    @Transactional
    public void dispatch(UUID orderId) {
        CustomerOrder order = orders.lockById(orderId).orElse(null);
        if (!needsRider(order) || offers.existsByOrderIdAndStatus(orderId, OfferStatus.PENDING)) {
            return;
        }
        Instant now = Instant.now();
        Restaurant restaurant = restaurants.findById(order.getRestaurantId()).orElseThrow();
        List<NearbyRider> nearby = new ArrayList<>(locations.nearest(restaurant.getLatitude(),
                restaurant.getLongitude(), properties.dispatchRadiusKm(), 500, now));
        // Riders not yet tried come first. The sort is stable, so nearest-first order is kept.
        Set<UUID> tried = offers.ridersAlreadyOffered(orderId);
        nearby.sort(Comparator.comparing((NearbyRider r) -> tried.contains(r.riderId())));

        for (NearbyRider candidate : nearby) {
            RiderProfile rider = riders.lockIfFree(candidate.riderId()).orElse(null);
            if (rider == null || !rider.isAvailable()) {
                continue;
            }
            long promised = rider.getActiveDeliveries()
                    + offers.countByRiderIdAndStatus(rider.getId(), OfferStatus.PENDING);
            if (promised >= rider.getCapacity()) {
                continue;
            }
            offers.save(new Offer(orderId, rider.getId(), now.plusSeconds(properties.offerTtlSeconds())));
            order.setDispatchNotBefore(now.plusSeconds(properties.offerTtlSeconds()));
            return;
        }
        order.setDispatchNotBefore(now.plusSeconds(properties.dispatchRetrySeconds()));
    }

    @Transactional
    public Map<String, Object> accept(UUID riderId, UUID offerId) {
        UUID orderId = offers.findOrderId(offerId, riderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Offer not found"));
        CustomerOrder order = orders.lockById(orderId).orElseThrow();
        RiderProfile rider = riders.lockById(riderId).orElseThrow();
        Offer offer = offers.findById(offerId).orElseThrow();

        // A retried request from the winning rider gets the same success answer.
        if (offer.getStatus() == OfferStatus.ACCEPTED && riderId.equals(order.getRiderId())) {
            return accepted(offer);
        }
        if (offer.getStatus() != OfferStatus.PENDING || !offer.getExpiresAt().isAfter(Instant.now())) {
            throw new ApiException(HttpStatus.CONFLICT, "Offer has expired");
        }
        if (!needsRider(order)) {
            throw new ApiException(HttpStatus.CONFLICT, "Order is no longer waiting for a rider");
        }
        if (rider.getActiveDeliveries() >= rider.getCapacity()) {
            throw new ApiException(HttpStatus.CONFLICT, "Rider is at capacity");
        }
        offer.setStatus(OfferStatus.ACCEPTED);
        order.setRiderId(riderId);
        order.setUpdatedAt(Instant.now());
        rider.setActiveDeliveries(rider.getActiveDeliveries() + 1);
        jdbc.update("insert into assignments (order_id, rider_id, offer_id) values (?, ?, ?)",
                orderId, riderId, offerId);
        orderService.addEvent(orderId, "RIDER_ASSIGNED", "A rider accepted the order");
        tracking.publishAfterCommit(orderId);
        return accepted(offer);
    }

    public List<Map<String, Object>> pendingOffers(UUID riderId) {
        return offers.findByRiderIdAndStatusAndExpiresAtAfter(riderId, OfferStatus.PENDING, Instant.now()).stream()
                .map(o -> Map.<String, Object>of("offer_id", o.getId(), "order_id", o.getOrderId()))
                .toList();
    }

    /** Expires an unanswered offer. The sweeper then queues the order for the next rider. */
    @Transactional
    public void expire(UUID offerId, UUID orderId) {
        CustomerOrder order = orders.lockById(orderId).orElseThrow();
        Offer offer = offers.findById(offerId).orElseThrow();
        if (offer.getStatus() == OfferStatus.PENDING && !offer.getExpiresAt().isAfter(Instant.now())) {
            offer.setStatus(OfferStatus.EXPIRED);
            order.setDispatchNotBefore(Instant.now());
        }
    }

    /** Puts a still-unassigned order back on the queue, so no order is lost. */
    @Transactional
    public void requeue(UUID orderId) {
        CustomerOrder order = orders.lockById(orderId).orElse(null);
        if (!needsRider(order) || order.getDispatchNotBefore().isAfter(Instant.now())) {
            return;
        }
        order.setDispatchNotBefore(Instant.now().plusSeconds(15));
        OutboxMessage message = new OutboxMessage();
        message.setId(UUID.randomUUID());
        message.setOrderId(orderId);
        outbox.save(message);
    }

    private boolean needsRider(CustomerOrder order) {
        return order != null && order.getStatus() == OrderStatus.READY && order.getRiderId() == null;
    }

    private Map<String, Object> accepted(Offer offer) {
        return Map.of("offer_id", offer.getId(), "order_id", offer.getOrderId(), "status", "ACCEPTED");
    }
}
