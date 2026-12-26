package com.rahulkarnati.tomato.orders;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.rahulkarnati.tomato.common.GeoPoint;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        OrderStatus status,
        BigDecimal total,
        boolean paid,
        @JsonProperty("customer_id") UUID customerId,
        @JsonProperty("restaurant_id") UUID restaurantId,
        @JsonProperty("rider_id") UUID riderId,
        @JsonProperty("drop_location") GeoPoint dropLocation,
        List<Item> items,
        @JsonProperty("created_at") Instant createdAt) {

    public record Item(String name, int quantity, BigDecimal price) {}

    public static OrderResponse from(Order order) {
        return new OrderResponse(
                order.getId(),
                order.getStatus(),
                order.getTotal(),
                order.isPaid(),
                order.getCustomerId(),
                order.getRestaurantId(),
                order.getRiderId(),
                new GeoPoint(order.getDropLat(), order.getDropLng()),
                order.getItems().stream()
                        .map(i -> new Item(i.getName(), i.getQuantity(), i.getPrice())).toList(),
                order.getCreatedAt());
    }
}
