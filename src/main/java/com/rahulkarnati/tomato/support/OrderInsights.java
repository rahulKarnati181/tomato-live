package com.rahulkarnati.tomato.support;

import com.rahulkarnati.tomato.auth.Restaurant;
import com.rahulkarnati.tomato.auth.RestaurantRepository;
import com.rahulkarnati.tomato.common.GeoPoint;
import com.rahulkarnati.tomato.dispatch.Offer;
import com.rahulkarnati.tomato.dispatch.OfferRepository;
import com.rahulkarnati.tomato.dispatch.OfferStatus;
import com.rahulkarnati.tomato.location.LocationService;
import com.rahulkarnati.tomato.location.RiderLocation;
import com.rahulkarnati.tomato.orders.Order;
import com.rahulkarnati.tomato.orders.OrderRepository;
import com.rahulkarnati.tomato.orders.OrderStatus;
import com.rahulkarnati.tomato.orders.OrderStatusHistory;
import com.rahulkarnati.tomato.support.DelayReport.Code;
import com.rahulkarnati.tomato.support.DelayReport.Reason;
import com.rahulkarnati.tomato.tracking.EtaCalculator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

// works out where an order is and why it is late, using only our own data and fixed rules
@Service
@RequiredArgsConstructor
public class OrderInsights {
    private static final Duration ACCEPT_LIMIT = Duration.ofMinutes(5);
    private static final Duration COOKING_LIMIT = Duration.ofMinutes(15);
    private static final Duration FIND_RIDER_LIMIT = Duration.ofMinutes(5);
    private static final Duration PICKUP_LIMIT = Duration.ofMinutes(10);
    private static final Duration TRIP_EXTRA = Duration.ofMinutes(10);
    private static final long LATE_AFTER_MINUTES = 5;

    private final OrderRepository orderRepository;
    private final RestaurantRepository restaurantRepository;
    private final OfferRepository offerRepository;
    private final LocationService locationService;
    private final EtaCalculator etaCalculator;

    public OrderFacts facts(UUID orderId) {
        Snapshot s = load(orderId);
        Integer seconds = secondsLeft(s);
        return new OrderFacts(orderId, s.order.getStatus(), s.order.isPaid(), s.order.getCreatedAt(),
                s.times.get(s.order.getStatus()), s.order.getRiderId() != null, s.riderAt != null,
                seconds == null ? null : (int) Math.ceil(seconds / 60.0));
    }

    public DelayReport delay(UUID orderId) {
        Snapshot s = load(orderId);
        OrderStatus status = s.order.getStatus();
        if (status == OrderStatus.CANCELLED) return new DelayReport(orderId, status, false, 0, List.of());

        long minutesLate = Math.max(0, Duration.between(promisedAt(s), expectedAt(s)).toMinutes());
        boolean late = minutesLate >= LATE_AFTER_MINUTES;
        List<Reason> reasons = reasons(s);
        if (late && reasons.isEmpty()) {
            reasons.add(new Reason(Code.SMALL_DELAYS, "Several steps each took a little longer than planned"));
        }
        return new DelayReport(orderId, status, late, minutesLate, reasons);
    }

    // each step has a time limit; every step over its limit becomes a reason
    private List<Reason> reasons(Snapshot s) {
        List<Reason> found = new ArrayList<>();
        Instant placed = s.order.getCreatedAt();
        Instant accepted = s.times.get(OrderStatus.ACCEPTED);
        Instant ready = s.times.get(OrderStatus.READY);
        Instant pickedUp = s.times.get(OrderStatus.PICKED_UP);
        Instant delivered = s.times.get(OrderStatus.DELIVERED);

        check(found, placed, accepted, ACCEPT_LIMIT,
                s.order.isPaid() ? Code.RESTAURANT_NOT_ACCEPTED : Code.AWAITING_PAYMENT,
                s.order.isPaid() ? "Waiting for the restaurant to accept: %d min" : "Waiting for payment: %d min");
        check(found, accepted, ready, COOKING_LIMIT, Code.KITCHEN_SLOW, "Preparing the food: %d min");
        check(found, ready, s.assigned, FIND_RIDER_LIMIT, Code.NO_RIDER_FOUND,
                "Finding a rider: %d min, with " + s.missedOffers + " offers not accepted in time");
        check(found, s.assigned, pickedUp, PICKUP_LIMIT, Code.RIDER_SLOW_TO_PICK_UP,
                "Waiting for the rider to pick up: %d min");
        check(found, pickedUp, delivered, trip(s).plus(TRIP_EXTRA), Code.SLOW_TRIP, "Trip to the customer: %d min");

        if (s.order.getRiderId() != null && s.riderAt == null && delivered == null) {
            found.add(new Reason(Code.RIDER_OFFLINE, "The rider's app has stopped sending its location"));
        }
        return found;
    }

    // a step that hasn't ended yet is measured up to now
    private void check(List<Reason> found, Instant from, Instant to, Duration limit, Code code, String text) {
        if (from == null) return;
        Duration took = Duration.between(from, to != null ? to : Instant.now());
        if (took.compareTo(limit) > 0) found.add(new Reason(code, text.formatted(took.toMinutes())));
    }

    // what we would have told the customer when the order was placed
    private Instant promisedAt(Snapshot s) {
        return s.order.getCreatedAt().plusSeconds(etaCalculator.seconds(OrderStatus.PLACED, null, s.restaurant, s.drop));
    }

    private Instant expectedAt(Snapshot s) {
        Instant delivered = s.times.get(OrderStatus.DELIVERED);
        if (delivered != null) return delivered;
        Integer left = secondsLeft(s);
        return Instant.now().plusSeconds(left == null ? 0 : left);
    }

    private Integer secondsLeft(Snapshot s) {
        OrderStatus status = s.order.getStatus();
        if (s.order.getRiderId() != null && s.riderAt == null) return null;   // rider offline: don't guess
        Integer left = etaCalculator.seconds(status, s.riderAt, s.restaurant, s.drop);
        if (status == OrderStatus.ACCEPTED) {   // take off the cooking time already spent
            Duration spent = Duration.between(s.times.get(OrderStatus.ACCEPTED), Instant.now());
            left -= (int) Math.min(spent.toSeconds(), COOKING_LIMIT.toSeconds());
        }
        return left;
    }

    private Duration trip(Snapshot s) {
        return Duration.ofSeconds(etaCalculator.seconds(OrderStatus.PICKED_UP, s.restaurant, s.restaurant, s.drop));
    }

    private record Snapshot(Order order, Map<OrderStatus, Instant> times, Instant assigned, long missedOffers,
                            GeoPoint riderAt, GeoPoint restaurant, GeoPoint drop) {}

    private Snapshot load(UUID orderId) {
        Order order = orderRepository.findById(orderId).orElseThrow();
        Restaurant r = restaurantRepository.findById(order.getRestaurantId()).orElseThrow();

        Map<OrderStatus, Instant> times = new EnumMap<>(OrderStatus.class);
        for (OrderStatusHistory h : orderRepository.findHistory(orderId)) times.put(h.getStatus(), h.getChangedAt());

        Instant assigned = offerRepository.findFirstByOrderIdAndStatus(orderId, OfferStatus.ACCEPTED)
                .map(Offer::getCreatedAt).orElse(null);
        long missed = offerRepository.countByOrderIdAndStatus(orderId, OfferStatus.EXPIRED);

        RiderLocation at = order.getRiderId() == null ? null : locationService.find(order.getRiderId());
        GeoPoint riderAt = at != null && at.online() ? new GeoPoint(at.lat(), at.lng()) : null;
        return new Snapshot(order, times, assigned, missed, riderAt,
                new GeoPoint(r.getLat(), r.getLng()), new GeoPoint(order.getDropLat(), order.getDropLng()));
    }
}