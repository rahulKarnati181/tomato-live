package com.rahulkarnati.tomato.orders;

import com.rahulkarnati.tomato.auth.CurrentUser;
import com.rahulkarnati.tomato.auth.Restaurant;
import com.rahulkarnati.tomato.auth.RestaurantRepository;
import com.rahulkarnati.tomato.auth.Role;
import com.rahulkarnati.tomato.common.ApiException;
import com.rahulkarnati.tomato.common.GeoPoint;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

@Service
@RequiredArgsConstructor
public class OrderService {
    private static final BigDecimal DEFAULT_PRICE = new BigDecimal("100.00");

    private final OrderRepository orderRepository;
    private final RestaurantRepository restaurantRepository;
    private final ApplicationEventPublisher applicationEventPublisher;

    public record CreateResult(OrderResponse order, boolean isNew) {}

    // not @Transactional on purpose: after a failed insert we need a fresh transaction to read
    public CreateResult create(CreateOrderRequest request, String key, UUID customerId) {
        Optional<Order> existing = orderRepository.findByCustomerIdAndIdempotencyKey(customerId, key);
        if (existing.isPresent()) {
            return new CreateResult(OrderResponse.from(existing.get()), false);
        }

        Restaurant restaurant = restaurantRepository.findById(request.restaurantId())
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                        "UNKNOWN_RESTAURANT", "Restaurant does not exist"));

        GeoPoint drop = request.dropLocation() != null
                ? request.dropLocation()
                : new GeoPoint(restaurant.getLat() + 0.01, restaurant.getLng() + 0.01);

        List<OrderItem> items = request.items().stream()
                .map(i -> new OrderItem(i.name(), i.quantity(),
                        i.price() != null ? i.price() : DEFAULT_PRICE))
                .toList();

        try {
            Order saved = orderRepository.save(new Order(customerId, restaurant.getId(), items, drop, key));
            return new CreateResult(OrderResponse.from(saved), true);
        } catch (DataIntegrityViolationException e) {
            // the same key arrived twice at the same moment and the other request won
            Order winner = orderRepository.findByCustomerIdAndIdempotencyKey(customerId, key).orElseThrow(() -> e);
            return new CreateResult(OrderResponse.from(winner), false);
        }
    }

    public OrderResponse get(UUID id, CurrentUser user) {
        Order order = orderRepository.findById(id).orElseThrow(this::notFound);
        checkInvolved(order, user);
        return OrderResponse.from(order);
    }

    @Transactional
    public OrderResponse changeStatus(UUID id, OrderStatus next, CurrentUser user) {
        Order order = orderRepository.findForUpdate(id).orElseThrow(this::notFound);
        checkInvolved(order, user);

        if (order.getStatus().canMoveTo(next)) {   // illegal moves are rejected by moveTo below
            checkRole(order, next, user);
            if (next == OrderStatus.ACCEPTED && !order.isPaid()) {
                throw new ApiException(HttpStatus.CONFLICT, "PAYMENT_REQUIRED",
                        "Order cannot be accepted before payment succeeds");
            }
        }
        order.moveTo(next, user.id());
        applicationEventPublisher.publishEvent(new OrderStatusChanged(order.getId(), order.getRiderId(), next));
        return OrderResponse.from(order);
    }

    private void checkInvolved(Order order, CurrentUser user) {
        boolean involved = switch (user.role()) {
            case ADMIN -> true;
            case CUSTOMER -> user.id().equals(order.getCustomerId());
            case RESTAURANT -> user.id().equals(order.getRestaurantId());
            case RIDER -> user.id().equals(order.getRiderId());
        };
        if (!involved) throw forbidden("This is not your order");
    }

    private void checkRole(Order order, OrderStatus next, CurrentUser user) {
        Role role = user.role();
        boolean allowed = switch (next) {
            case ACCEPTED, READY -> role == Role.RESTAURANT;
            case PICKED_UP, DELIVERED -> role == Role.RIDER;
            case CANCELLED -> role == Role.ADMIN || role == Role.RESTAURANT
                    || (role == Role.CUSTOMER && order.getStatus() == OrderStatus.PLACED);
            case PLACED -> false;
        };
        if (!allowed) throw forbidden("Your role cannot make this change");
    }

    private ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order does not exist");
    }

    private ApiException forbidden(String message) {
        return new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", message);
    }
}
