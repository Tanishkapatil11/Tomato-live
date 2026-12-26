package com.tomatolive.common;

public final class Geo {

    private static final double EARTH_KM = 6371.0088;

    private Geo() {
    }

    public static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_KM * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    public static void checkCoordinate(double latitude, double longitude) {
        if (latitude < -85 || latitude > 85 || longitude < -180 || longitude > 180) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "Latitude must be within ±85 and longitude within ±180");
        }
    }
}
