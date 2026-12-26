package com.tomatolive.order;

import com.tomatolive.common.CurrentUser;
import com.tomatolive.tracking.TrackingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orders;
    private final TrackingService tracking;

    public OrderController(OrderService orders, TrackingService tracking) {
        this.orders = orders;
        this.tracking = tracking;
    }

    /** The raw bytes are hashed to detect a reused Idempotency-Key with a different body. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderDtos.OrderView create(@RequestHeader(value = "Idempotency-Key", required = false) String key,
                                      @RequestBody byte[] body) {
        return orders.create(CurrentUser.require(), key, body);
    }

    @GetMapping
    public List<OrderDtos.OrderView> list(@RequestParam(required = false) String status) {
        return orders.list(CurrentUser.require(), status);
    }

    @GetMapping("/{id}")
    public OrderDtos.OrderView get(@PathVariable UUID id) {
        return orders.get(CurrentUser.require(), id);
    }

    @PostMapping("/{id}/status")
    public OrderDtos.OrderView status(@PathVariable UUID id, @Valid @RequestBody OrderDtos.StatusRequest request) {
        return orders.changeStatus(CurrentUser.require(), id, request);
    }

    @GetMapping("/{id}/track")
    public SseEmitter track(@PathVariable UUID id) {
        orders.get(CurrentUser.require(), id); // rejects callers who may not see this order
        return tracking.subscribe(id);
    }
}
