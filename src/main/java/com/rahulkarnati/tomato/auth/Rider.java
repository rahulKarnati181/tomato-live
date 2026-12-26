package com.rahulkarnati.tomato.auth;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Entity
@Table(name = "riders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Rider {
    @Id
    private UUID id;   // same id as the user
    private int capacity;
    private int activeOrders;

    public Rider(UUID id, int capacity) {
        this.id = id;
        this.capacity = capacity;
    }
    public void takeOrder() { this.activeOrders++; }

    public void finishOrder() { this.activeOrders--; }
}
