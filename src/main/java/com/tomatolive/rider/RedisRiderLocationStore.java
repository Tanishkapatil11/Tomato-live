package com.tomatolive.rider;

import com.tomatolive.config.AppProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Component
@Profile("!test")
public class RedisRiderLocationStore implements RiderLocationStore {

    static final String GEO_KEY = "riders:geo";
    static final String SEEN_KEY = "riders:seen";

    private final StringRedisTemplate redis;
    private final AppProperties properties;

    public RedisRiderLocationStore(StringRedisTemplate redis, AppProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    @Override
    public void save(UUID riderId, double latitude, double longitude, Instant observedAt) {
        redis.opsForGeo().add(GEO_KEY, new Point(longitude, latitude), riderId.toString());
        redis.opsForZSet().add(SEEN_KEY, riderId.toString(), observedAt.toEpochMilli());
    }

    @Override
    public boolean isOnline(UUID riderId, Instant now) {
        return latest(riderId, now).isPresent();
    }

    @Override
    public Optional<NearbyRider> latest(UUID riderId, Instant now) {
        Double seen = redis.opsForZSet().score(SEEN_KEY, riderId.toString());
        if (seen == null) {
            return Optional.empty();
        }
        long observed = seen.longValue();
        if (now.toEpochMilli() - observed > properties.riderOfflineSeconds() * 1000L) {
            return Optional.empty();
        }
        List<Point> points = redis.opsForGeo().position(GEO_KEY, riderId.toString());
        if (points == null || points.isEmpty() || points.get(0) == null) {
            return Optional.empty();
        }
        Point point = points.get(0);
        return Optional.of(new NearbyRider(riderId, point.getY(), point.getX(), 0));
    }

    @Override
    public List<NearbyRider> nearest(double latitude, double longitude, double radiusKm, int limit, Instant now) {
        GeoResults<RedisGeoCommands.GeoLocation<String>> results = redis.opsForGeo().radius(
                GEO_KEY,
                new Circle(new Point(longitude, latitude), new Distance(radiusKm, Metrics.KILOMETERS)),
                RedisGeoCommands.GeoRadiusCommandArgs.newGeoRadiusArgs()
                        .includeDistance().includeCoordinates().sortAscending());
        List<NearbyRider> riders = new ArrayList<>();
        if (results == null) {
            return riders;
        }
        for (GeoResult<RedisGeoCommands.GeoLocation<String>> result : results) {
            UUID riderId = UUID.fromString(result.getContent().getName());
            if (!isOnline(riderId, now)) {
                continue;
            }
            Point point = result.getContent().getPoint();
            riders.add(new NearbyRider(riderId, point.getY(), point.getX(), result.getDistance().getValue()));
            if (riders.size() == limit) {
                break; // limit is applied after offline riders are filtered out
            }
        }
        return riders;
    }

    @Override
    public void removeStale(Instant now) {
        double cutoff = now.toEpochMilli() - properties.riderOfflineSeconds() * 1000L;
        var stale = redis.opsForZSet().rangeByScore(SEEN_KEY, 0, cutoff);
        if (stale == null || stale.isEmpty()) {
            return;
        }
        for (String id : stale) {
            redis.opsForGeo().remove(GEO_KEY, id);
            redis.opsForZSet().remove(SEEN_KEY, id);
        }
    }
}
