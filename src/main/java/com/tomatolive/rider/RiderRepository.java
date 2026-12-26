package com.tomatolive.rider;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface RiderRepository extends JpaRepository<RiderProfile, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RiderProfile r where r.id = :id")
    Optional<RiderProfile> lockById(@Param("id") UUID id);

    /** Skips a rider another transaction holds, so dispatch never waits and never deadlocks. */
    @Query(value = "select * from riders where id = :id for update skip locked", nativeQuery = true)
    Optional<RiderProfile> lockIfFree(@Param("id") UUID id);

    @Query("select count(r) from RiderProfile r where r.activeDeliveries > r.capacity")
    long countCapacityViolations();
}
