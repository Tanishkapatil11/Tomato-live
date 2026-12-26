package com.tomatolive.restaurant;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public final class RestaurantDtos {
    private RestaurantDtos() {}

    public record Place(@NotBlank String address, double latitude, double longitude) {}

    public record RestaurantSetup(@NotNull Place place, Boolean available, @Size(max = 160) String name) {}

    public record MenuCreate(@NotBlank @Size(max = 160) String name, @Min(1) int price) {}

    public record RestaurantCard(UUID id, String name, String address, double latitude, double longitude, boolean available) {}

    public record MenuCard(UUID id, String name, int price, boolean available) {}

    public record RestaurantPage(int page, List<RestaurantCard> restaurants) {}

    public record MenuPage(int page, List<MenuCard> items) {}
}
