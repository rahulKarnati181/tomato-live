package com.rahulkarnati.tomato.tracking;

import com.rahulkarnati.tomato.common.GeoPoint;
import com.rahulkarnati.tomato.orders.OrderStatus;
import org.springframework.stereotype.Component;

// a simple estimate: straight-line distance, stretched to look like roads, at city speed
@Component
public class EtaCalculator {
    private static final double SPEED_KMH = 20;
    private static final double ROAD_FACTOR = 1.3;
    private static final int COOKING = 15 * 60;       // seconds
    private static final int FINDING_RIDER = 5 * 60;
    private static final int PICKUP = 2 * 60;

    // rider is null when there is no rider yet; returns null when there is nothing to estimate
    public Integer seconds(OrderStatus status, GeoPoint rider, GeoPoint restaurant, GeoPoint drop) {
        int lastLeg = travel(restaurant, drop);
        return switch (status) {
            case PLACED, ACCEPTED -> COOKING + FINDING_RIDER + lastLeg;
            case READY -> rider == null
                    ? FINDING_RIDER + lastLeg
                    : travel(rider, restaurant) + PICKUP + lastLeg;
            case PICKED_UP -> rider == null ? null : travel(rider, drop);
            case DELIVERED, CANCELLED -> null;
        };
    }

    private int travel(GeoPoint from, GeoPoint to) {
        return (int) Math.round(distanceKm(from, to) * ROAD_FACTOR / SPEED_KMH * 3600);
    }

    // haversine formula: distance between two points on a sphere
    static double distanceKm(GeoPoint a, GeoPoint b) {
        double dLat = Math.toRadians(b.lat() - a.lat());
        double dLng = Math.toRadians(b.lng() - a.lng());
        double h = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(Math.toRadians(a.lat())) * Math.cos(Math.toRadians(b.lat()))
                * Math.pow(Math.sin(dLng / 2), 2);
        return 2 * 6371 * Math.asin(Math.sqrt(h));
    }
}