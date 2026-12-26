package com.rahulkarnati.tomato.dispatch;

import java.util.UUID;

public record RiderAssigned(UUID orderId, UUID riderId) {}