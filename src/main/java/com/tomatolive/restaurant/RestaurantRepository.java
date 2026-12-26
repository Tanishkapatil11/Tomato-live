package com.tomatolive.restaurant;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RestaurantRepository extends JpaRepository<Restaurant, UUID> {
    Optional<Restaurant> findByOwnerId(UUID ownerId);
    List<Restaurant> findByAvailableTrueOrderByNameAsc();
}
