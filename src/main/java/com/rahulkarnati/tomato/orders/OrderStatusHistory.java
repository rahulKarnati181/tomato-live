package com.rahulkarnati.tomato.orders;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "order_status_history")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrderStatusHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Enumerated(EnumType.STRING)
    private OrderStatus status;
    private UUID changedBy;
    private Instant changedAt;

    public OrderStatusHistory(OrderStatus status, UUID changedBy) {
        this.status = status;
        this.changedBy = changedBy;
        this.changedAt = Instant.now();
    }
}