package com.rahulkarnati.tomato.location;

import java.util.UUID;

public record NearbyRider(UUID riderId, double distanceKm) {}