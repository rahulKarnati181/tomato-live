package com.rahulkarnati.tomato.payments;

import com.rahulkarnati.tomato.common.ApiException;
import com.rahulkarnati.tomato.orders.Order;
import com.rahulkarnati.tomato.orders.OrderRepository;
import com.rahulkarnati.tomato.orders.OrderStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class PaymentService {
    private final OrderRepository orders;
    private final PaymentEventRepository events;

    @Transactional
    public String handle(WebhookEvent event) {
        if (!"payment.succeeded".equals(event.type())) return "ignored";
        if (event.id() == null || event.data() == null
                || event.data().orderId() == null || event.data().amount() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Incomplete payment event");
        }

        // lock first, so two copies of the same event are handled one after the other
        Order order = orders.findForUpdate(event.data().orderId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "ORDER_NOT_FOUND", "Order does not exist"));

        if (events.existsById(event.id())) return "duplicate";

        if (order.getTotal().compareTo(event.data().amount()) != 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "AMOUNT_MISMATCH",
                    "Amount does not match the order total");
        }
        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_CANCELLED", "Order is cancelled");
        }

        events.save(new PaymentEvent(event.id(), order.getId(), event.data().amount(), Instant.now()));
        order.markPaid();
        return "processed";
    }
}
