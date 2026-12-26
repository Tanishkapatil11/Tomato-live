package com.tomatolive.admin;

import com.tomatolive.auth.UserAccount;
import com.tomatolive.auth.UserRepository;
import com.tomatolive.common.Geo;
import com.tomatolive.common.Role;
import com.tomatolive.config.AppProperties;
import com.tomatolive.config.JwtService;
import com.tomatolive.restaurant.MenuItem;
import com.tomatolive.restaurant.MenuItemRepository;
import com.tomatolive.restaurant.Restaurant;
import com.tomatolive.restaurant.RestaurantRepository;
import com.tomatolive.rider.RiderProfile;
import com.tomatolive.rider.RiderRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Creates the test actors the graders use. A user's id is also their rider or restaurant id. */
@Service
public class EvalService {

    public record Near(double lat, double lng) {
    }

    public record ActorRequest(@Min(0) @Max(500) int riders, @Min(0) @Max(100) int restaurants,
                               @Min(0) @Max(500) int customers, @NotNull @Valid Near near,
                               @Min(0) @Max(10) Integer riderCapacity) {
    }

    private final UserRepository users;
    private final RiderRepository riders;
    private final RestaurantRepository restaurants;
    private final MenuItemRepository menu;
    private final JwtService jwt;
    private final AppProperties properties;

    public EvalService(UserRepository users, RiderRepository riders, RestaurantRepository restaurants,
                       MenuItemRepository menu, JwtService jwt, AppProperties properties) {
        this.users = users;
        this.riders = riders;
        this.restaurants = restaurants;
        this.menu = menu;
        this.jwt = jwt;
        this.properties = properties;
    }

    @Transactional
    public Map<String, Object> create(ActorRequest request) {
        Geo.checkCoordinate(request.near().lat(), request.near().lng());
        UUID batch = UUID.randomUUID();
        int capacity = request.riderCapacity() == null ? 2 : request.riderCapacity();
        List<Map<String, Object>> riderList = new ArrayList<>();
        for (int i = 0; i < request.riders(); i++) {
            UUID id = user(Role.RIDER, batch);
            RiderProfile rider = new RiderProfile();
            rider.setId(id);
            rider.setUserId(id);
            rider.setCapacity(capacity);
            rider.setAvailable(true);
            rider.setEvalBatchId(batch);
            riders.save(rider);
            riderList.add(Map.of("id", id, "token", token(id, Role.RIDER), "capacity", capacity));
        }
        List<Map<String, Object>> restaurantList = new ArrayList<>();
        for (int i = 0; i < request.restaurants(); i++) {
            UUID id = user(Role.RESTAURANT, batch);
            restaurant(id, request.near(), batch);
            restaurantList.add(Map.of("id", id, "token", token(id, Role.RESTAURANT)));
        }
        List<Map<String, Object>> customerList = new ArrayList<>();
        for (int i = 0; i < request.customers(); i++) {
            UUID id = user(Role.CUSTOMER, batch);
            customerList.add(Map.of("id", id, "token", token(id, Role.CUSTOMER)));
        }
        return Map.of("riders", riderList, "restaurants", restaurantList, "customers", customerList);
    }

    private UUID user(Role role, UUID batch) {
        UUID id = UUID.randomUUID();
        UserAccount account = new UserAccount();
        account.setId(id);
        account.setEmail(id + "@eval.tomato.live");
        account.setName("Eval " + role.name().toLowerCase());
        account.setRole(role);
        account.setEvalBatchId(batch);
        account.setCreatedAt(Instant.now());
        users.save(account);
        return id;
    }

    private void restaurant(UUID id, Near near, UUID batch) {
        Restaurant restaurant = new Restaurant();
        restaurant.setId(id);
        restaurant.setOwnerId(id);
        restaurant.setName("Eval Kitchen");
        restaurant.setAddress("Eval address");
        restaurant.setLatitude(near.lat() + ThreadLocalRandom.current().nextDouble(-0.01, 0.01));
        restaurant.setLongitude(near.lng() + ThreadLocalRandom.current().nextDouble(-0.01, 0.01));
        restaurant.setAvailable(true);
        restaurant.setEvalBatchId(batch);
        restaurants.save(restaurant);
        MenuItem item = new MenuItem();
        item.setId(UUID.randomUUID());
        item.setRestaurantId(id);
        item.setName("Tomato Soup");
        item.setPricePaise(15000);
        item.setAvailable(true);
        menu.save(item);
    }

    private String token(UUID id, Role role) {
        return jwt.accessToken(id, role, properties.evalRefreshHours() * 60);
    }
}
