package com.tomatolive.rider;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.tomatolive.common.ApiException;
import com.tomatolive.common.CurrentUser;
import com.tomatolive.common.Geo;
import com.tomatolive.common.Role;
import com.tomatolive.dispatch.DispatchService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders/{id}")
public class RiderController {

    public record LocationRequest(@NotNull @JsonAlias("lat") Double latitude,
                                  @NotNull @JsonAlias({"lng", "lon"}) Double longitude) {
    }

    private final RiderLocationStore locations;
    private final DispatchService dispatch;

    public RiderController(RiderLocationStore locations, DispatchService dispatch) {
        this.locations = locations;
        this.dispatch = dispatch;
    }

    /** Writes to Redis only. PostgreSQL is never touched by a location ping. */
    @PostMapping("/location")
    public Map<String, Object> location(@PathVariable UUID id, @Valid @RequestBody LocationRequest request) {
        requireSelf(id);
        Geo.checkCoordinate(request.latitude(), request.longitude());
        Instant now = Instant.now();
        locations.save(id, request.latitude(), request.longitude(), now);
        return Map.of("received", true, "at", now.toString());
    }

    @GetMapping("/offers")
    public Map<String, Object> offers(@PathVariable UUID id) {
        requireSelf(id);
        List<Map<String, Object>> pending = dispatch.pendingOffers(id);
        return Map.of("offers", pending);
    }

    @PostMapping("/offers/{offerId}/accept")
    public Map<String, Object> accept(@PathVariable UUID id, @PathVariable UUID offerId) {
        requireSelf(id);
        return dispatch.accept(id, offerId);
    }

    private void requireSelf(UUID id) {
        var principal = CurrentUser.requireRole(Role.RIDER);
        if (!principal.id().equals(id)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "A rider can only act for themselves");
        }
    }
}
