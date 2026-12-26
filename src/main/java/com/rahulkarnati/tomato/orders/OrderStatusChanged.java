package com.rahulkarnati.tomato.orders;

import java.util.UUID;

public record OrderStatusChanged(UUID orderId, UUID riderId, OrderStatus status) {}