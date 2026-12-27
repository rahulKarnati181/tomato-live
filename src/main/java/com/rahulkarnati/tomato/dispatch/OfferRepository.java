package com.rahulkarnati.tomato.dispatch;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OfferRepository extends JpaRepository<Offer, UUID> {

    // what the rider sees: offers that can still be accepted
    @Query("""
            select o from Offer o
            where o.riderId = :riderId and o.status = PENDING and o.expiresAt > :now
            order by o.createdAt""")
    List<Offer> findOpen(@Param("riderId") UUID riderId, @Param("now") Instant now);

    @Query("""
            select count(o) from Offer o
            where o.riderId = :riderId and o.status = PENDING and o.expiresAt > :now""")
    long countOpen(@Param("riderId") UUID riderId, @Param("now") Instant now);

    boolean existsByOrderIdAndStatus(UUID orderId, OfferStatus status);

    // only the order id, so we can lock the order before loading the offer itself
    @Query("select o.orderId from Offer o where o.id = :id and o.riderId = :riderId")
    Optional<UUID> findOrderId(@Param("id") UUID id, @Param("riderId") UUID riderId);

    // riders already asked about this order, one row per offer
    @Query("select o.riderId from Offer o where o.orderId = :orderId")
    List<UUID> findRidersAsked(@Param("orderId") UUID orderId);

    // riders with room: orders in hand + open offers is below capacity
    @Query("""
            select r.id from Rider r
            where r.id in :ids and r.activeOrders +
                (select count(o) from Offer o
                 where o.riderId = r.id and o.status = PENDING and o.expiresAt > :now) < r.capacity""")
    List<UUID> findRidersWithRoom(@Param("ids") Collection<UUID> ids, @Param("now") Instant now);

    // orders that are ready but have no rider and no open offer
    @Query("""
            select o.id from Order o
            where o.status = READY and o.riderId is null and not exists
                (select 1 from Offer f
                 where f.orderId = o.id and f.status = PENDING and f.expiresAt > :now)
            order by o.createdAt""")
    List<UUID> findOrdersWaiting(@Param("now") Instant now);

    @Modifying
    @Query("""
            update Offer o set o.status = EXPIRED
            where o.orderId = :orderId and o.status = PENDING and o.expiresAt <= :now""")
    void expireOld(@Param("orderId") UUID orderId, @Param("now") Instant now);

    @Modifying
    @Query("""
            update Offer o set o.status = CANCELLED
            where o.orderId = :orderId and o.status in (PENDING, ACCEPTED)""")
    void cancelAll(@Param("orderId") UUID orderId);

    long countByOrderIdAndStatus(UUID orderId, OfferStatus status);

    Optional<Offer> findFirstByOrderIdAndStatus(UUID orderId, OfferStatus status);

}