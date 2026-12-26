package com.rahulkarnati.tomato.location;

import lombok.RequiredArgsConstructor;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Point;
import org.springframework.data.geo.Metrics;

import org.springframework.data.redis.domain.geo.GeoReference;

import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class LocationService {
    private static final String GEO = "riders:geo";
    private static final String LAST_SEEN = "riders:last_seen";
    private static final long OFFLINE_AFTER_MS = 60_000;
    private static final long FORGET_AFTER_MS = 24 * 60 * 60 * 1000L;

    private final StringRedisTemplate redis;

    // both writes go to Redis in one round trip
    public void update(UUID riderId, double lat, double lng) {
        byte[] geoKey = GEO.getBytes(StandardCharsets.UTF_8);
        byte[] seenKey = LAST_SEEN.getBytes(StandardCharsets.UTF_8);
        byte[] member = riderId.toString().getBytes(StandardCharsets.UTF_8);

        redis.executePipelined((RedisCallback<Object>) connection -> {
            connection.geoCommands().geoAdd(geoKey, new Point(lng, lat), member);   // longitude first
            connection.zSetCommands().zAdd(seenKey, System.currentTimeMillis(), member);
            return null;
        });
    }

    public RiderLocation find(UUID riderId) {
        String id = riderId.toString();
        Double seen = redis.opsForZSet().score(LAST_SEEN, id);
        if (seen == null) {
            return new RiderLocation(riderId, false, null, null, null);   // no ping in the last 24h
        }
        Instant lastSeen = Instant.ofEpochMilli(seen.longValue());

        List<Point> points = redis.opsForGeo().position(GEO, id);
        Point p = points == null || points.isEmpty() ? null : points.get(0);
        if (p == null || !isFresh(seen)) {
            return new RiderLocation(riderId, false, null, null, lastSeen);   // offline: only last seen
        }
        return new RiderLocation(riderId, true, p.getY(), p.getX(), lastSeen);
    }

    // online riders within the radius, nearest first
    public List<NearbyRider> nearest(double lat, double lng, double radiusKm, int limit) {
        GeoResults<RedisGeoCommands.GeoLocation<String>> found = redis.opsForGeo().search(
                GEO,
                GeoReference.fromCoordinate(lng, lat),
                new Distance(radiusKm, Metrics.KILOMETERS),
                RedisGeoCommands.GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().sortAscending().limit(limit));
        if (found == null || found.getContent().isEmpty()) return List.of();

        Object[] ids = found.getContent().stream().map(r -> (Object) r.getContent().getName()).toArray();
        List<Double> seen = redis.opsForZSet().score(LAST_SEEN, ids);

        List<NearbyRider> online = new ArrayList<>();
        for (int i = 0; i < ids.length; i++) {
            if (isFresh(seen.get(i))) {
                online.add(new NearbyRider(UUID.fromString((String) ids[i]),
                        found.getContent().get(i).getDistance().getValue()));
            }
        }
        return online;
    }


    // silent for 60s: off the map, but we remember when we last saw them (for 24h)
    @Scheduled(fixedDelay = 5000)
    public void removeSilentRiders() {
        long now = System.currentTimeMillis();
        Set<String> silent = redis.opsForZSet().rangeByScore(LAST_SEEN, 0, now - OFFLINE_AFTER_MS);
        if (silent == null || silent.isEmpty()) return;
        redis.opsForGeo().remove(GEO, silent.toArray(new String[0]));
        redis.opsForZSet().removeRangeByScore(LAST_SEEN, 0, now - FORGET_AFTER_MS);
    }

    private boolean isFresh(Double seenAt) {
        return seenAt != null && System.currentTimeMillis() - seenAt < OFFLINE_AFTER_MS;
    }
}
