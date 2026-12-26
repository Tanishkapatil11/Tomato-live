package com.tomatolive.restaurant;

import com.tomatolive.common.CurrentUser;
import com.tomatolive.common.Role;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/restaurants")
public class RestaurantController {

    private final RestaurantService restaurants;

    public RestaurantController(RestaurantService restaurants) {
        this.restaurants = restaurants;
    }

    @GetMapping
    public RestaurantDtos.RestaurantPage list(@RequestParam(defaultValue = "0") int page) {
        CurrentUser.require();
        return restaurants.list(page);
    }

    @GetMapping("/{id}/menu")
    public RestaurantDtos.MenuPage menu(@PathVariable UUID id, @RequestParam(defaultValue = "0") int page) {
        CurrentUser.require();
        return restaurants.menu(id, page);
    }

    @PutMapping("/me")
    public RestaurantDtos.RestaurantCard update(@Valid @RequestBody RestaurantDtos.RestaurantSetup setup) {
        var principal = CurrentUser.requireRole(Role.RESTAURANT, Role.ADMIN);
        return restaurants.updateMine(principal.id(), setup);
    }

    @PostMapping("/me/menu")
    public RestaurantDtos.MenuCard addMenu(@Valid @RequestBody RestaurantDtos.MenuCreate request) {
        var principal = CurrentUser.requireRole(Role.RESTAURANT, Role.ADMIN);
        return restaurants.addMenu(principal.id(), request);
    }
}
