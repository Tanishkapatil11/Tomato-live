package com.tomatolive.rider;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RiderLocationStore {

    void save(UUID riderId, double latitude, double longitude, Instant observedAt);

    boolean isOnline(UUID riderId, Instant now);

    Optional<NearbyRider> latest(UUID riderId, Instant now);

    List<NearbyRider> nearest(double latitude, double longitude, double radiusKm, int limit, Instant now);

    default void removeStale(Instant now) {
    }
}
