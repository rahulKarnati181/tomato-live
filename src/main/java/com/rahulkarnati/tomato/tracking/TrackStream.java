package com.rahulkarnati.tomato.tracking;

import com.rahulkarnati.tomato.orders.OrderStatus;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

// one connected client watching one order
@Getter
@RequiredArgsConstructor
class TrackStream {

    record Change(String event, OrderStatus status, UUID riderId) {
        boolean isLast() {
            return event.equals("status")
                    && (status == OrderStatus.DELIVERED || status == OrderStatus.CANCELLED);
        }
    }

    private final UUID orderId;
    private final SseEmitter emitter;
    private final BlockingQueue<Change> changes = new LinkedBlockingQueue<>();

    private OrderStatus status;
    private UUID riderId;

    synchronized void orderChanged(OrderStatus next, UUID rider) {
        if (status != null && next.ordinal() < status.ordinal()) return;            // old news, arrived late
        if (next == status && (rider == null || rider.equals(riderId))) return;     // nothing new
        status = next;
        if (rider != null) riderId = rider;
        changes.add(new Change("status", status, riderId));
    }

    synchronized void riderMoved(UUID movedRider) {
        // if this client is slow, skip: a newer location is always coming
        if (movedRider.equals(riderId) && changes.isEmpty()) changes.add(current());
    }

    synchronized Change current() {
        return new Change("location", status, riderId);
    }
}