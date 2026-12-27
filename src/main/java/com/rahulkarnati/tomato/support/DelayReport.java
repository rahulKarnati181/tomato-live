package com.rahulkarnati.tomato.support;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.rahulkarnati.tomato.orders.OrderStatus;

import java.util.List;
import java.util.UUID;

public record DelayReport(
        @JsonProperty("order_id") UUID orderId,
        OrderStatus status,
        boolean late,
        @JsonProperty("minutes_late") long minutesLate,
        List<Reason> reasons) {

    public enum Code {
        AWAITING_PAYMENT, RESTAURANT_NOT_ACCEPTED, KITCHEN_SLOW, NO_RIDER_FOUND,
        RIDER_SLOW_TO_PICK_UP, RIDER_OFFLINE, SLOW_TRIP, SMALL_DELAYS
    }

    public record Reason(Code code, String detail) {}
}