package com.rahulkarnati.tomato.support;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.rahulkarnati.tomato.orders.OrderStatus;

import java.time.Instant;
import java.util.UUID;

// what the assistant may know about an order: no names, no coordinates, no customer id
public record OrderFacts(
        @JsonProperty("order_id") UUID orderId,
        OrderStatus status,
        boolean paid,
        @JsonProperty("placed_at") Instant placedAt,
        @JsonProperty("status_since") Instant statusSince,
        @JsonProperty("rider_assigned") boolean riderAssigned,
        @JsonProperty("rider_online") boolean riderOnline,
        @JsonProperty("eta_minutes") Integer etaMinutes) {}