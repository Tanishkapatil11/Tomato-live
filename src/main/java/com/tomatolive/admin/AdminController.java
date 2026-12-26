package com.tomatolive.admin;

import com.tomatolive.common.CurrentUser;
import com.tomatolive.common.OrderStatus;
import com.tomatolive.common.Role;
import com.tomatolive.order.OrderRepository;
import com.tomatolive.support.DelayClassifier;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
public class AdminController {

    private final OrderRepository orders;

    public AdminController(OrderRepository orders) {
        this.orders = orders;
    }

    /** Delay reason for every open order, for the operations team. */
    @GetMapping("/api/admin/delays")
    public List<Map<String, Object>> delays() {
        CurrentUser.requireRole(Role.ADMIN);
        Instant now = Instant.now();
        return orders.findAll().stream()
                .filter(o -> o.getStatus() != OrderStatus.DELIVERED && o.getStatus() != OrderStatus.CANCELLED)
                .map(o -> Map.<String, Object>of("order_id", o.getId(), "status", o.getStatus(),
                        "delay_reason", DelayClassifier.classify(o, now)))
                .toList();
    }
}
