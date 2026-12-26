package com.tomatolive.tracking;

import com.tomatolive.common.Geo;
import com.tomatolive.common.OrderStatus;
import com.tomatolive.config.AppProperties;
import com.tomatolive.order.CustomerOrder;
import com.tomatolive.order.OrderRepository;
import com.tomatolive.restaurant.Restaurant;
import com.tomatolive.restaurant.RestaurantRepository;
import com.tomatolive.rider.NearbyRider;
import com.tomatolive.rider.RiderLocationStore;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Live tracking over SSE. Subscribers are held in memory, so this assumes one app instance. */
@Service
public class TrackingService {

    private static final int PREPARATION_SECONDS = 600;

    private final Map<UUID, List<SseEmitter>> subscribers = new ConcurrentHashMap<>();
    private final OrderRepository orders;
    private final RestaurantRepository restaurants;
    private final RiderLocationStore locations;
    private final AppProperties properties;

    public TrackingService(OrderRepository orders, RestaurantRepository restaurants,
                           RiderLocationStore locations, AppProperties properties) {
        this.orders = orders;
        this.restaurants = restaurants;
        this.locations = locations;
        this.properties = properties;
    }

    public SseEmitter subscribe(UUID orderId) {
        SseEmitter emitter = new SseEmitter(30 * 60 * 1000L);
        subscribers.computeIfAbsent(orderId, id -> new CopyOnWriteArrayList<>()).add(emitter);
        emitter.onCompletion(() -> remove(orderId, emitter));
        emitter.onTimeout(() -> remove(orderId, emitter));
        emitter.onError(error -> remove(orderId, emitter));
        send(orderId, emitter, snapshot(orderId));
        return emitter;
    }

    /** Subscribers must never see a change that later rolls back. */
    public void publishAfterCommit(UUID orderId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            publish(orderId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publish(orderId);
            }
        });
    }

    /** Sends the rider position and ETA every 2 seconds. This also works as the heartbeat. */
    @Scheduled(fixedDelay = 2000)
    public void publishAll() {
        subscribers.keySet().forEach(this::publish);
    }

    public Map<String, Object> snapshot(UUID orderId) {
        CustomerOrder order = orders.findById(orderId).orElseThrow();
        Instant now = Instant.now();
        NearbyRider rider = order.getRiderId() == null ? null
                : locations.latest(order.getRiderId(), now).orElse(null);
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("order_id", orderId);
        event.put("status", order.getStatus().name());
        event.put("rider_id", order.getRiderId());
        event.put("rider_lat", rider == null ? null : rider.latitude());
        event.put("rider_lng", rider == null ? null : rider.longitude());
        event.put("eta_seconds", eta(order, rider));
        event.put("timestamp", now.toString());
        return event;
    }

    private Long eta(CustomerOrder order, NearbyRider rider) {
        if (order.getStatus() == OrderStatus.DELIVERED || order.getStatus() == OrderStatus.CANCELLED) {
            return null;
        }
        if (order.getStatus() == OrderStatus.PICKED_UP && rider != null) {
            return travelSeconds(Geo.haversineKm(rider.latitude(), rider.longitude(),
                    order.getDestLat(), order.getDestLng()));
        }
        Restaurant restaurant = restaurants.findById(order.getRestaurantId()).orElseThrow();
        double km = Geo.haversineKm(restaurant.getLatitude(), restaurant.getLongitude(),
                order.getDestLat(), order.getDestLng());
        if (rider != null) {
            km += Geo.haversineKm(rider.latitude(), rider.longitude(),
                    restaurant.getLatitude(), restaurant.getLongitude());
        }
        boolean cooking = order.getStatus() == OrderStatus.PLACED || order.getStatus() == OrderStatus.ACCEPTED;
        return travelSeconds(km) + (cooking ? PREPARATION_SECONDS : 0);
    }

    private long travelSeconds(double km) {
        return Math.round(km / properties.etaSpeedKmh() * 3600);
    }

    private void publish(UUID orderId) {
        List<SseEmitter> list = subscribers.get(orderId);
        if (list == null) {
            return;
        }
        Map<String, Object> event = snapshot(orderId);
        list.forEach(emitter -> send(orderId, emitter, event));
    }

    private void send(UUID orderId, SseEmitter emitter, Map<String, Object> event) {
        try {
            emitter.send(SseEmitter.event().name("update").data(event));
            Object status = event.get("status");
            if ("DELIVERED".equals(status) || "CANCELLED".equals(status)) {
                emitter.complete();
                remove(orderId, emitter);
            }
        } catch (IOException | IllegalStateException disconnected) {
            remove(orderId, emitter);
        }
    }

    private void remove(UUID orderId, SseEmitter emitter) {
        subscribers.computeIfPresent(orderId, (id, list) -> {
            list.remove(emitter);
            return list.isEmpty() ? null : list;
        });
    }
}
