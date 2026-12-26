package com.rahulkarnati.tomato.location;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.UUID;

public record RiderLocation(
        @JsonProperty("rider_id") UUID riderId,
        boolean online,
        Double lat,
        Double lng,
        @JsonProperty("last_seen") Instant lastSeen) {}
