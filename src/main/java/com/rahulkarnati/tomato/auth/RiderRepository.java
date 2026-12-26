package com.rahulkarnati.tomato.auth;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface RiderRepository extends JpaRepository<Rider, UUID> {

    // waits for the lock: used when a rider accepts, delivers or loses an order
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Rider r where r.id = :id")
    Optional<Rider> findForUpdate(@Param("id") UUID id);

    // never waits: if another worker holds this rider, returns empty and we try the next one
    @Query(value = "select * from riders where id = :id for update skip locked", nativeQuery = true)
    Optional<Rider> tryLock(@Param("id") UUID id);
}
