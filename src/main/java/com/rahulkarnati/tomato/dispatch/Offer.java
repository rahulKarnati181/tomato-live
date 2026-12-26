package com.rahulkarnati.tomato.dispatch;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "offers")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Offer {
    public static final Duration TIME_TO_ACCEPT = Duration.ofSeconds(30);

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private UUID orderId;
    private UUID riderId;
    @Enumerated(EnumType.STRING)
    private OfferStatus status;
    private Instant createdAt;
    private Instant expiresAt;

    public Offer(UUID orderId, UUID riderId) {
        this.orderId = orderId;
        this.riderId = riderId;
        this.status = OfferStatus.PENDING;
        this.createdAt = Instant.now();
        this.expiresAt = createdAt.plus(TIME_TO_ACCEPT);
    }

    public boolean isExpired() {
        return status == OfferStatus.EXPIRED
                || (status == OfferStatus.PENDING && !Instant.now().isBefore(expiresAt));
    }

    public void accept() { this.status = OfferStatus.ACCEPTED; }
}