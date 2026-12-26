package com.rahulkarnati.tomato.orders;


import com.rahulkarnati.tomato.common.ApiException;
import com.rahulkarnati.tomato.common.GeoPoint;
import jakarta.persistence.*;
import lombok.*;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Order {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID customerId;
    private UUID restaurantId;
    private UUID riderId;
    @Enumerated(EnumType.STRING)
    private OrderStatus status;
    private boolean paid;
    private BigDecimal total;
    private double dropLat;
    private double dropLng;
    private String idempotencyKey;
    private Instant createdAt;

    @OneToMany(cascade = CascadeType.ALL, fetch = FetchType.EAGER)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private List<OrderItem> items = new ArrayList<>();

    @OneToMany(cascade = CascadeType.ALL)
    @JoinColumn(name = "order_id", nullable = false, updatable = false)
    private List<OrderStatusHistory> history = new ArrayList<>();

    public Order(UUID customerId, UUID restaurantId, List<OrderItem> items,
                 GeoPoint drop, String idempotencyKey) {
        this.customerId = customerId;
        this.restaurantId = restaurantId;
        this.items.addAll(items);
        this.total = items.stream()
                .map(i -> i.getPrice().multiply(BigDecimal.valueOf(i.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        this.dropLat = drop.lat();
        this.dropLng = drop.lng();
        this.idempotencyKey = idempotencyKey;
        this.createdAt = Instant.now();
        this.status = OrderStatus.PLACED;
        this.history.add(new OrderStatusHistory(status, customerId));
    }

    // the only way to change status, so every change is checked and recorded
    public void moveTo(OrderStatus next, UUID changedBy) {
        if (!status.canMoveTo(next)) {
            throw new ApiException(HttpStatus.CONFLICT, "ILLEGAL_TRANSITION",
                    "Cannot move order from " + status + " to " + next);
        }
        this.status = next;
        this.history.add(new OrderStatusHistory(next, changedBy));
    }

    public void markPaid() { this.paid = true; }

    public void assignTo(UUID riderId) { this.riderId = riderId; }
}
