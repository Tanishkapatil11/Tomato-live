package com.tomatolive.order;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<CustomerOrder, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CustomerOrder o where o.id = :id")
    Optional<CustomerOrder> lockById(@Param("id") UUID id);

    List<CustomerOrder> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);

    List<CustomerOrder> findByRestaurantIdOrderByCreatedAtDesc(UUID restaurantId);

    List<CustomerOrder> findByRiderIdOrderByCreatedAtDesc(UUID riderId);

    @Query("""
            select o.id from CustomerOrder o
            where o.status = com.tomatolive.common.OrderStatus.READY
              and o.riderId is null
              and o.dispatchNotBefore <= :now
            order by o.readyAt
            """)
    List<UUID> findDueForDispatch(@Param("now") Instant now);
}
