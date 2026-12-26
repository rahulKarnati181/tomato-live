package com.rahulkarnati.tomato.tracking;

import com.rahulkarnati.tomato.auth.CurrentUser;
import com.rahulkarnati.tomato.auth.Restaurant;
import com.rahulkarnati.tomato.auth.RestaurantRepository;
import com.rahulkarnati.tomato.common.GeoPoint;
import com.rahulkarnati.tomato.dispatch.RiderAssigned;
import com.rahulkarnati.tomato.location.LocationService;
import com.rahulkarnati.tomato.location.RiderLocation;
import com.rahulkarnati.tomato.location.RiderMoved;
import com.rahulkarnati.tomato.orders.OrderResponse;
import com.rahulkarnati.tomato.orders.OrderService;
import com.rahulkarnati.tomato.orders.OrderStatus;
import com.rahulkarnati.tomato.orders.OrderStatusChanged;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class TrackingService {
    private static final long MAX_CONNECTION_MS = Duration.ofHours(1).toMillis();
    private static final int QUIET_SECONDS = 15;

    private final OrderService orders;
    private final RestaurantRepository restaurants;
    private final LocationService locations;
    private final EtaCalculator eta;

    private final Set<TrackStream> streams = ConcurrentHashMap.newKeySet();

    public SseEmitter open(UUID orderId, CurrentUser user) {
        TrackStream stream = new TrackStream(orderId, new SseEmitter(MAX_CONNECTION_MS));
        streams.add(stream);   // listen first, then read: a change in between is not lost
        try {
            OrderResponse order = orders.get(orderId, user);   // also checks that this user may see it
            Restaurant r = restaurants.findById(order.restaurantId()).orElseThrow();
            stream.orderChanged(order.status(), order.riderId());

            GeoPoint restaurant = new GeoPoint(r.getLat(), r.getLng());
            stream.getEmitter().onTimeout(stream.getEmitter()::complete);
            Thread.startVirtualThread(() -> send(stream, restaurant, order.dropLocation()));
            return stream.getEmitter();
        } catch (RuntimeException e) {
            streams.remove(stream);
            throw e;
        }
    }

    // one virtual thread per client, so a slow client can't delay riders or other clients
    private void send(TrackStream stream, GeoPoint restaurant, GeoPoint drop) {
        try {
            while (streams.contains(stream)) {
                TrackStream.Change change = stream.getChanges().poll(QUIET_SECONDS, TimeUnit.SECONDS);
                if (change == null) change = stream.current();   // keeps the connection open, and shows a rider going offline

                stream.getEmitter().send(SseEmitter.event()
                        .name(change.event())
                        .data(describe(stream.getOrderId(), change, restaurant, drop)));
                if (change.isLast()) {
                    stream.getEmitter().complete();
                    return;
                }
            }
        } catch (IOException | IllegalStateException e) {
            log.debug("Client stopped tracking order {}", stream.getOrderId());
        } catch (Exception e) {
            log.warn("Tracking failed for order {}", stream.getOrderId(), e);
            stream.getEmitter().complete();   // the client reconnects and gets the current state
        } finally {
            streams.remove(stream);
        }
    }

    private TrackingUpdate describe(UUID orderId, TrackStream.Change change, GeoPoint restaurant, GeoPoint drop) {
        OrderStatus status = change.status();
        if (change.riderId() == null || change.isLast()) {
            return new TrackingUpdate(orderId, status, change.riderId(), false, null, null,
                    eta.seconds(status, null, restaurant, drop), minutes(eta.seconds(status, null, restaurant, drop)));
        }
        RiderLocation at = locations.find(change.riderId());
        GeoPoint rider = at.online() ? new GeoPoint(at.lat(), at.lng()) : null;
        // assigned rider is offline: we don't know where they are, so we don't guess
        Integer seconds = rider == null ? null : eta.seconds(status, rider, restaurant, drop);
        return new TrackingUpdate(orderId, status, change.riderId(), at.online(), rider, at.lastSeen(),
                seconds, minutes(seconds));
    }

    private Integer minutes(Integer seconds) {
        return seconds == null ? null : (int) Math.ceil(seconds / 60.0);
    }

    // ---- what makes a client get an update ----

    @TransactionalEventListener   // after commit, so clients never see a change that was rolled back
    public void onStatus(OrderStatusChanged e) {
        orderChanged(e.orderId(), e.status(), e.riderId());
    }

    @TransactionalEventListener
    public void onAssigned(RiderAssigned e) {
        orderChanged(e.orderId(), OrderStatus.READY, e.riderId());
    }

    @EventListener
    public void onMove(RiderMoved e) {
        streams.forEach(s -> s.riderMoved(e.riderId()));
    }

    private void orderChanged(UUID orderId, OrderStatus status, UUID riderId) {
        streams.stream().filter(s -> s.getOrderId().equals(orderId))
                .forEach(s -> s.orderChanged(status, riderId));
    }

    // on shutdown: end the open streams, or the server would wait for them
    @EventListener(ContextClosedEvent.class)
    public void closeAll() {
        streams.forEach(s -> s.getEmitter().complete());
        streams.clear();
    }
}