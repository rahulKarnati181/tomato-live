package com.rahulkarnati.tomato.orders;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    Optional<Order> findByCustomerIdAndIdempotencyKey(UUID customerId, String idempotencyKey);

    // locks the row, so two requests can't change the same order at once
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findForUpdate(@Param("id") UUID id);

    List<Order> findTop5ByCustomerIdOrderByCreatedAtDesc(UUID customerId);

    List<Order> findTop100ByOrderByCreatedAtDesc();

    // when the order entered each status
    @Query("select h from Order o join o.history h where o.id = :id order by h.changedAt")
    List<OrderStatusHistory> findHistory(@Param("id") UUID id);
}
