package com.rahulkarnati.tomato.dispatch;

import com.rahulkarnati.tomato.auth.Restaurant;
import com.rahulkarnati.tomato.auth.RestaurantRepository;
import com.rahulkarnati.tomato.auth.Rider;
import com.rahulkarnati.tomato.auth.RiderRepository;
import com.rahulkarnati.tomato.common.ApiException;
import com.rahulkarnati.tomato.location.LocationService;
import com.rahulkarnati.tomato.location.NearbyRider;
import com.rahulkarnati.tomato.orders.Order;
import com.rahulkarnati.tomato.orders.OrderRepository;
import com.rahulkarnati.tomato.orders.OrderStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

// lock order everywhere: the order row first, then the rider row
@Service
@RequiredArgsConstructor
public class DispatchService {
    private static final double RADIUS_KM = 5;
    private static final int MAX_CANDIDATES = 500;

    private final OrderRepository orderRepository;
    private final RiderRepository riderRepository;
    private final RestaurantRepository restaurantRepository;
    private final OfferRepository offerRepository;
    private final LocationService locationService;
    private final ApplicationEventPublisher applicationEventPublisher;

    // called by a worker: offers the order to the nearest rider with room
    @Transactional
    public void dispatch(UUID orderId) {
        Order order = orderRepository.findForUpdate(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.READY || order.getRiderId() != null) return;

        offerRepository.expireOld(orderId, Instant.now());
        if (offerRepository.existsByOrderIdAndStatus(orderId, OfferStatus.PENDING)) return;   // someone is still deciding

        for (UUID riderId : candidates(order)) {
            Rider rider = riderRepository.tryLock(riderId).orElse(null);
            if (rider == null) continue;   // another worker is using this rider right now

            // check again now that we hold the lock
            if (rider.getActiveOrders() + offerRepository.countOpen(riderId, Instant.now()) < rider.getCapacity()) {
                offerRepository.save(new Offer(orderId, riderId));
                return;
            }
        }
        // nobody free: the sweeper puts the order back in the queue
    }

    // riders not asked yet come first, then nearest first
    private List<UUID> candidates(Order order) {
        Restaurant from = restaurantRepository.findById(order.getRestaurantId()).orElseThrow();
        List<UUID> nearby = locationService.nearest(from.getLat(), from.getLng(), RADIUS_KM, MAX_CANDIDATES)
                .stream().map(NearbyRider::riderId).toList();
        if (nearby.isEmpty()) return List.of();

        Set<UUID> withRoom = new HashSet<>(offerRepository.findRidersWithRoom(nearby, Instant.now()));
        List<UUID> asked = offerRepository.findRidersAsked(order.getId());
        return nearby.stream()
                .filter(withRoom::contains)
                .sorted(Comparator.comparingInt(id -> Collections.frequency(asked, id)))   // keeps distance order on ties
                .toList();
    }

    @Transactional
    public Offer accept(UUID riderId, UUID offerId) {
        UUID orderId = offerRepository.findOrderId(offerId, riderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "OFFER_NOT_FOUND", "Offer does not exist"));

        // everyone who wants this order waits here, one at a time
        Order order = orderRepository.findForUpdate(orderId).orElseThrow();
        Offer offer = offerRepository.findById(offerId).orElseThrow();

        if (offer.getStatus() == OfferStatus.ACCEPTED) return offer;   // same accept sent twice
        if (offer.isExpired()) throw conflict("OFFER_EXPIRED", "This offer has expired");
        if (offer.getStatus() != OfferStatus.PENDING
                || order.getStatus() != OrderStatus.READY || order.getRiderId() != null) {
            throw conflict("OFFER_NOT_AVAILABLE", "This order is no longer available");
        }

        Rider rider = riderRepository.findForUpdate(riderId).orElseThrow();
        if (rider.getActiveOrders() >= rider.getCapacity()) {
            throw conflict("RIDER_AT_CAPACITY", "You already have the maximum number of orders");
        }

        offer.accept();
        rider.takeOrder();
        order.assignTo(riderId);
        applicationEventPublisher.publishEvent(new RiderAssigned(orderId, riderId));
        return offer;
    }

    private ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}