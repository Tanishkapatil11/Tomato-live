package com.tomatolive.order;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.auth.UserAccount;
import com.tomatolive.auth.UserRepository;
import com.tomatolive.common.ApiException;
import com.tomatolive.common.AuthPrincipal;
import com.tomatolive.common.Geo;
import com.tomatolive.common.Hashes;
import com.tomatolive.common.OrderStatus;
import com.tomatolive.common.PaymentStatus;
import com.tomatolive.common.Role;
import com.tomatolive.config.AppProperties;
import com.tomatolive.dispatch.OutboxMessage;
import com.tomatolive.dispatch.OutboxRepository;
import com.tomatolive.payment.Payment;
import com.tomatolive.payment.PaymentRepository;
import com.tomatolive.restaurant.MenuItem;
import com.tomatolive.restaurant.MenuItemRepository;
import com.tomatolive.restaurant.Restaurant;
import com.tomatolive.restaurant.RestaurantRepository;
import com.tomatolive.rider.RiderProfile;
import com.tomatolive.rider.RiderRepository;
import com.tomatolive.tracking.TrackingService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository orders;
    private final OrderItemRepository items;
    private final OrderEventRepository events;
    private final IdempotencyRepository idempotency;
    private final RestaurantRepository restaurants;
    private final MenuItemRepository menuItems;
    private final PaymentRepository payments;
    private final RiderRepository riders;
    private final UserRepository users;
    private final OutboxRepository outbox;
    private final AppProperties properties;
    private final ObjectMapper json;
    private final TransactionTemplate transactions;
    private final TrackingService tracking;

    public OrderService(OrderRepository orders, OrderItemRepository items, OrderEventRepository events,
                        IdempotencyRepository idempotency, RestaurantRepository restaurants,
                        MenuItemRepository menuItems, PaymentRepository payments, RiderRepository riders,
                        UserRepository users, OutboxRepository outbox, AppProperties properties, ObjectMapper json,
                        TransactionTemplate transactions,
                        TrackingService tracking) {
        this.orders = orders;
        this.items = items;
        this.events = events;
        this.idempotency = idempotency;
        this.restaurants = restaurants;
        this.menuItems = menuItems;
        this.payments = payments;
        this.riders = riders;
        this.users = users;
        this.outbox = outbox;
        this.properties = properties;
        this.json = json;
        this.transactions = transactions;
        this.tracking = tracking;
    }

    public OrderDtos.OrderView create(AuthPrincipal customer, String key, byte[] rawBody) {
        if (customer.role() != Role.CUSTOMER) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Only a customer can place an order");
        }
        if (key == null || !key.matches("[A-Za-z0-9._:-]{1,128}")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid idempotency key");
        }
        OrderDtos.CreateOrderRequest request = readRequest(rawBody);
        String hash = Hashes.sha256(rawBody);
        IdempotencyKey idempotencyKey = new IdempotencyKey(customer.id(), key);
        var existing = idempotency.findById(idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), hash);
        }
        try {
            return transactions.execute(status -> insert(customer.id(), idempotencyKey, hash, request));
        } catch (DataIntegrityViolationException conflict) {
            IdempotencyRecord winner = idempotency.findById(idempotencyKey)
                    .orElseThrow(() -> conflict);
            return replay(winner, hash);
        }
    }

    public OrderDtos.OrderView get(AuthPrincipal principal, UUID orderId) {
        CustomerOrder order = orders.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order not found"));
        assertCanRead(principal, order);
        return view(order, true);
    }

    public List<OrderDtos.OrderView> list(AuthPrincipal principal, String status) {
        List<CustomerOrder> found = switch (principal.role()) {
            case CUSTOMER -> orders.findByCustomerIdOrderByCreatedAtDesc(principal.id());
            case RESTAURANT -> {
                Restaurant restaurant = restaurants.findByOwnerId(principal.id())
                        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Restaurant not found"));
                yield orders.findByRestaurantIdOrderByCreatedAtDesc(restaurant.getId());
            }
            case RIDER -> orders.findByRiderIdOrderByCreatedAtDesc(principal.id());
            case ADMIN -> orders.findAll();
        };
        return found.stream()
                .filter(order -> status == null || status.isBlank()
                        || ("ACTIVE".equalsIgnoreCase(status)
                        ? order.getStatus() != OrderStatus.DELIVERED && order.getStatus() != OrderStatus.CANCELLED
                        : order.getStatus().name().equalsIgnoreCase(status)))
                .map(order -> view(order, false))
                .toList();
    }

    @Transactional
    public OrderDtos.OrderView changeStatus(AuthPrincipal principal, UUID orderId, OrderDtos.StatusRequest request) {
        CustomerOrder order = orders.lockById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order not found"));
        OrderStatus target = request.status();
        if (target == OrderStatus.CANCELLED && (request.reason() == null || request.reason().isBlank())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "A cancellation reason is required");
        }
        authorizeTransition(principal, order, target);
        OrderStateMachine.assertTransition(order.getStatus(), target, order.getPaymentStatus());
        if (target == OrderStatus.PICKED_UP && order.getRiderId() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "No rider has accepted this order yet");
        }
        Instant now = Instant.now();
        order.setStatus(target);
        order.setUpdatedAt(now);
        String note = switch (target) {
            case ACCEPTED -> {
                order.setAcceptedAt(now);
                yield "Restaurant accepted the order";
            }
            case READY -> {
                order.setReadyAt(now);
                order.setDispatchNotBefore(now.plusSeconds(15));
                yield "Order is ready for pickup";
            }
            case PICKED_UP -> {
                order.setPickedUpAt(now);
                yield "Rider picked up the order";
            }
            case DELIVERED -> {
                order.setDeliveredAt(now);
                releaseRider(order.getRiderId());
                yield "Order delivered";
            }
            case CANCELLED -> {
                order.setCancelledAt(now);
                order.setCancelReason(request.reason().trim());
                yield request.reason().trim();
            }
            case PLACED -> "Placed";
        };
        addEvent(order.getId(), target.name(), note);
        if (target == OrderStatus.READY) {
            enqueueDispatch(order.getId());
        }
        tracking.publishAfterCommit(order.getId());
        return view(order, true);
    }

    public CustomerOrder require(UUID orderId) {
        return orders.findById(orderId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order not found"));
    }

    public void addEvent(UUID orderId, String status, String note) {
        OrderEvent event = new OrderEvent();
        event.setOrderId(orderId);
        event.setStatus(status);
        event.setNote(note);
        event.setCreatedAt(Instant.now());
        events.save(event);
    }

    public OrderDtos.OrderView view(CustomerOrder order, boolean includeTimeline) {
        List<OrderDtos.Line> lines = items.findByOrderId(order.getId()).stream()
                .map(item -> new OrderDtos.Line(item.getMenuItemId(), item.getName(), item.getQuantity(), item.getUnitPricePaise()))
                .toList();
        List<OrderDtos.TimelineEvent> timeline = includeTimeline
                ? events.findByOrderIdOrderByIdAsc(order.getId()).stream()
                .map(event -> new OrderDtos.TimelineEvent(event.getStatus(), event.getNote(), event.getCreatedAt()))
                .toList()
                : List.of();
        return new OrderDtos.OrderView(
                order.getId(), order.getStatus(), order.getPaymentStatus(), order.getTotalPaise(),
                order.getSubtotalPaise(), order.getTaxPaise(), order.getDeliveryFeePaise(), "INR",
                order.getCustomerId(), order.getRestaurantId(), order.getRiderId(),
                new OrderDtos.Destination(order.getDestAddress(), order.getDestLat(), order.getDestLng()),
                lines, timeline, order.getCreatedAt(), order.getUpdatedAt());
    }

    private OrderDtos.OrderView insert(UUID customerId, IdempotencyKey key, String hash, OrderDtos.CreateOrderRequest request) {
        Geo.checkCoordinate(request.destination().latitude(), request.destination().longitude());
        Restaurant restaurant = restaurants.findById(request.restaurantId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Restaurant not found"));
        if (!restaurant.isAvailable()) {
            throw new ApiException(HttpStatus.CONFLICT, "Restaurant unavailable");
        }
        UserAccount customer = users.findById(customerId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Account no longer exists"));
        int subtotal = 0;
        List<OrderItem> lines = new ArrayList<>();
        CustomerOrder order = new CustomerOrder();
        order.setId(UUID.randomUUID());
        for (OrderDtos.CreateItem requested : request.items()) {
            MenuItem menuItem = menuItems.findById(requested.itemId())
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "Menu item does not exist"));
            if (!menuItem.getRestaurantId().equals(restaurant.getId()) || !menuItem.isAvailable()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Menu item is not sold by this restaurant");
            }
            if (requested.quantity() < 1) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Quantity must be at least 1");
            }
            subtotal += Math.multiplyExact(menuItem.getPricePaise(), requested.quantity());
            OrderItem line = new OrderItem();
            line.setId(UUID.randomUUID());
            line.setOrderId(order.getId());
            line.setMenuItemId(menuItem.getId());
            line.setName(menuItem.getName());
            line.setQuantity(requested.quantity());
            line.setUnitPricePaise(menuItem.getPricePaise());
            lines.add(line);
        }
        int tax = subtotal * properties.taxPercent() / 100;
        int total = subtotal + tax + properties.deliveryFeePaise();
        Instant now = Instant.now();
        order.setCustomerId(customerId);
        order.setRestaurantId(restaurant.getId());
        order.setStatus(OrderStatus.PLACED);
        order.setPaymentStatus(PaymentStatus.PENDING);
        order.setSubtotalPaise(subtotal);
        order.setTaxPaise(tax);
        order.setDeliveryFeePaise(properties.deliveryFeePaise());
        order.setTotalPaise(total);
        order.setDestAddress(request.destination().address().trim());
        order.setDestLat(request.destination().latitude());
        order.setDestLng(request.destination().longitude());
        order.setEvalBatchId(customer.getEvalBatchId());
        order.setCreatedAt(now);
        order.setUpdatedAt(now);
        orders.save(order);
        items.saveAll(lines);
        Payment payment = new Payment();
        payment.setOrderId(order.getId());
        payment.setStatus(PaymentStatus.PENDING);
        payment.setAmountPaise(total);
        payment.setUpdatedAt(now);
        payments.save(payment);
        addEvent(order.getId(), OrderStatus.PLACED.name(), "Customer placed the order");
        OrderDtos.OrderView snapshot = view(order, true);
        IdempotencyRecord record = new IdempotencyRecord();
        record.setId(key);
        record.setOrderId(order.getId());
        record.setRequestHash(hash);
        record.setCreatedAt(now);
        try {
            record.setResponseJson(json.writeValueAsString(snapshot));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        idempotency.saveAndFlush(record);
        return snapshot;
    }

    private OrderDtos.CreateOrderRequest readRequest(byte[] rawBody) {
        try {
            OrderDtos.CreateOrderRequest request = json.readValue(rawBody, OrderDtos.CreateOrderRequest.class);
            if (request == null || request.restaurantId() == null || request.items() == null || request.items().isEmpty()
                    || request.destination() == null || request.destination().address() == null
                    || request.destination().address().isBlank()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Restaurant, items and destination are required");
            }
            for (OrderDtos.CreateItem item : request.items()) {
                if (item.itemId() == null || item.quantity() < 1) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "Each item needs an id and a quantity of at least 1");
                }
            }
            return request;
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Request body is not valid JSON");
        }
    }

    private OrderDtos.OrderView replay(IdempotencyRecord record, String hash) {
        if (!record.getRequestHash().equals(hash)) {
            throw new ApiException(HttpStatus.CONFLICT, "Key already used with different order data");
        }
        try {
            return json.readValue(record.getResponseJson(), OrderDtos.OrderView.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void authorizeTransition(AuthPrincipal principal, CustomerOrder order, OrderStatus target) {
        switch (target) {
            case ACCEPTED, READY -> {
                if (principal.role() != Role.RESTAURANT && principal.role() != Role.ADMIN) {
                    throw new ApiException(HttpStatus.FORBIDDEN, "Only the restaurant can move the order to " + target);
                }
                Restaurant restaurant = restaurants.findById(order.getRestaurantId()).orElseThrow();
                if (principal.role() == Role.RESTAURANT && !restaurant.getOwnerId().equals(principal.id())) {
                    throw new ApiException(HttpStatus.FORBIDDEN, "This order belongs to another restaurant");
                }
            }
            case PICKED_UP, DELIVERED -> {
                if (principal.role() != Role.RIDER && principal.role() != Role.ADMIN) {
                    throw new ApiException(HttpStatus.FORBIDDEN, "Only the assigned rider can move the order to " + target);
                }
                if (principal.role() == Role.RIDER && (order.getRiderId() == null || !order.getRiderId().equals(principal.id()))) {
                    throw new ApiException(HttpStatus.FORBIDDEN, "This order is not assigned to you");
                }
            }
            case CANCELLED -> {
                boolean customer = principal.role() == Role.CUSTOMER && order.getCustomerId().equals(principal.id());
                Restaurant restaurant = restaurants.findById(order.getRestaurantId()).orElseThrow();
                boolean restaurantOwner = principal.role() == Role.RESTAURANT && restaurant.getOwnerId().equals(principal.id());
                if (!customer && !restaurantOwner && principal.role() != Role.ADMIN) {
                    throw new ApiException(HttpStatus.FORBIDDEN, "You cannot cancel this order");
                }
            }
            case PLACED -> throw new ApiException(HttpStatus.CONFLICT, "An order cannot be moved back to PLACED");
        }
    }

    private void assertCanRead(AuthPrincipal principal, CustomerOrder order) {
        switch (principal.role()) {
            case ADMIN -> {
            }
            case CUSTOMER -> {
                if (!order.getCustomerId().equals(principal.id())) {
                    throw new ApiException(HttpStatus.NOT_FOUND, "Order not found");
                }
            }
            case RESTAURANT -> {
                Restaurant restaurant = restaurants.findByOwnerId(principal.id()).orElse(null);
                if (restaurant == null || !restaurant.getId().equals(order.getRestaurantId())) {
                    throw new ApiException(HttpStatus.FORBIDDEN, "This order belongs to another restaurant");
                }
            }
            case RIDER -> {
                if (order.getRiderId() == null || !order.getRiderId().equals(principal.id())) {
                    throw new ApiException(HttpStatus.FORBIDDEN, "This order is not assigned to you");
                }
            }
        }
    }

    private void releaseRider(UUID riderId) {
        if (riderId == null) {
            return;
        }
        RiderProfile rider = riders.lockById(riderId)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "Assigned rider no longer exists"));
        rider.setActiveDeliveries(Math.max(0, rider.getActiveDeliveries() - 1));
        rider.setCompletedDeliveries(rider.getCompletedDeliveries() + 1);
    }

    private void enqueueDispatch(UUID orderId) {
        OutboxMessage message = new OutboxMessage();
        message.setId(UUID.randomUUID());
        message.setOrderId(orderId);
        message.setPublished(false);
        message.setCreatedAt(Instant.now());
        outbox.save(message);
    }
}
