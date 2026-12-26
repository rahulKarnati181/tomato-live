package com.rahulkarnati.tomato.dispatch;

import com.rahulkarnati.tomato.auth.RiderRepository;
import com.rahulkarnati.tomato.orders.OrderStatus;
import com.rahulkarnati.tomato.orders.OrderStatusChanged;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class OrderEventsListener {
    private final DispatchQueue queue;
    private final OfferRepository offers;
    private final RiderRepository riders;

    // runs inside the same transaction as the status change: both happen, or neither
    @EventListener
    public void freeRider(OrderStatusChanged event) {
        boolean cancelled = event.status() == OrderStatus.CANCELLED;
        if (cancelled) offers.cancelAll(event.orderId());

        if ((cancelled || event.status() == OrderStatus.DELIVERED) && event.riderId() != null) {
            riders.findForUpdate(event.riderId()).orElseThrow().finishOrder();
        }
    }

    // runs only after the commit, so a worker never sees an order that isn't READY yet
    @TransactionalEventListener
    public void startDispatch(OrderStatusChanged event) {
        if (event.status() == OrderStatus.READY) queue.add(event.orderId());
    }
}