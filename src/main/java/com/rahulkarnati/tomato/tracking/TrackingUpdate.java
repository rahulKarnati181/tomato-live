package com.rahulkarnati.tomato.tracking;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.rahulkarnati.tomato.common.GeoPoint;
import com.rahulkarnati.tomato.orders.OrderStatus;

import java.time.Instant;
import java.util.UUID;

// every event carries the full picture, so the client never has to merge anything
public record TrackingUpdate(
        @JsonProperty("order_id") UUID orderId,
        OrderStatus status,
        @JsonProperty("rider_id") UUID riderId,
        @JsonProperty("rider_online") boolean riderOnline,
        @JsonProperty("rider_location") GeoPoint riderLocation,
        @JsonProperty("rider_last_seen") Instant riderLastSeen,
        @JsonProperty("eta_seconds") Integer etaSeconds,
        @JsonProperty("eta_minutes") Integer etaMinutes) {}