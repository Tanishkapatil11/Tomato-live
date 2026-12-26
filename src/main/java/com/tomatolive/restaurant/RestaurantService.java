package com.tomatolive.restaurant;

import com.tomatolive.common.ApiException;
import com.tomatolive.common.Geo;
import com.tomatolive.common.Role;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class RestaurantService {

    private final RestaurantRepository restaurants;
    private final MenuItemRepository menuItems;

    public RestaurantService(RestaurantRepository restaurants, MenuItemRepository menuItems) {
        this.restaurants = restaurants;
        this.menuItems = menuItems;
    }

    public RestaurantDtos.RestaurantPage list(int page) {
        var cards = restaurants.findByAvailableTrueOrderByNameAsc().stream().map(this::card).toList();
        return new RestaurantDtos.RestaurantPage(Math.max(page, 0), cards);
    }

    public RestaurantDtos.MenuPage menu(UUID restaurantId, int page) {
        Restaurant restaurant = restaurants.findById(restaurantId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Restaurant not found"));
        if (!restaurant.isAvailable()) {
            throw new ApiException(HttpStatus.CONFLICT, "Restaurant unavailable");
        }
        var items = menuItems.findByRestaurantIdAndAvailableTrue(restaurantId).stream()
                .map(item -> new RestaurantDtos.MenuCard(item.getId(), item.getName(), item.getPricePaise(), item.isAvailable()))
                .toList();
        return new RestaurantDtos.MenuPage(Math.max(page, 0), items);
    }

    @Transactional
    public RestaurantDtos.RestaurantCard updateMine(UUID ownerId, RestaurantDtos.RestaurantSetup setup) {
        Geo.checkCoordinate(setup.place().latitude(), setup.place().longitude());
        Restaurant restaurant = restaurants.findByOwnerId(ownerId).orElseGet(() -> {
            Restaurant created = new Restaurant();
            created.setId(UUID.randomUUID());
            created.setOwnerId(ownerId);
            created.setName("Restaurant");
            created.setAvailable(false);
            return created;
        });
        if (setup.name() != null && !setup.name().isBlank()) {
            restaurant.setName(setup.name().trim());
        }
        restaurant.setAddress(setup.place().address().trim());
        restaurant.setLatitude(setup.place().latitude());
        restaurant.setLongitude(setup.place().longitude());
        if (setup.available() != null) {
            restaurant.setAvailable(setup.available());
        }
        return card(restaurants.save(restaurant));
    }

    @Transactional
    public RestaurantDtos.MenuCard addMenu(UUID ownerId, RestaurantDtos.MenuCreate request) {
        Restaurant restaurant = restaurants.findByOwnerId(ownerId)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "Set the restaurant place before adding a menu"));
        MenuItem item = new MenuItem();
        item.setId(UUID.randomUUID());
        item.setRestaurantId(restaurant.getId());
        item.setName(request.name().trim());
        item.setPricePaise(request.price());
        item.setAvailable(true);
        menuItems.save(item);
        return new RestaurantDtos.MenuCard(item.getId(), item.getName(), item.getPricePaise(), true);
    }

    public Restaurant requireOwned(UUID ownerId) {
        return restaurants.findByOwnerId(ownerId)
                .orElseThrow(() -> new ApiException(HttpStatus.FORBIDDEN, "No restaurant is linked to this account"));
    }

    public RestaurantDtos.RestaurantCard card(Restaurant restaurant) {
        return new RestaurantDtos.RestaurantCard(restaurant.getId(), restaurant.getName(), restaurant.getAddress(),
                restaurant.getLatitude(), restaurant.getLongitude(), restaurant.isAvailable());
    }

    public static void requireRestaurantRole(Role role) {
        if (role != Role.RESTAURANT && role != Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Restaurant role is required");
        }
    }
}
