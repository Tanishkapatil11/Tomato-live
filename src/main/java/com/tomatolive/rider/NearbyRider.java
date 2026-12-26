package com.tomatolive.rider;

import java.util.UUID;

public record NearbyRider(UUID riderId, double latitude, double longitude, double distanceKm) {
}
