CREATE TABLE users (
    id UUID PRIMARY KEY,
    email VARCHAR(180) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    password_hash VARCHAR(100),
    role VARCHAR(20) NOT NULL,
    phone VARCHAR(30),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    eval_batch_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE refresh_sessions (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users (id),
    token_hash VARCHAR(128) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE restaurants (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL UNIQUE REFERENCES users (id),
    name VARCHAR(160) NOT NULL,
    address VARCHAR(240) NOT NULL,
    latitude DOUBLE PRECISION NOT NULL,
    longitude DOUBLE PRECISION NOT NULL,
    available BOOLEAN NOT NULL DEFAULT FALSE,
    eval_batch_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE menu_items (
    id UUID PRIMARY KEY,
    restaurant_id UUID NOT NULL REFERENCES restaurants (id),
    name VARCHAR(160) NOT NULL,
    price_paise INTEGER NOT NULL CHECK (price_paise > 0),
    available BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE riders (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL UNIQUE REFERENCES users (id),
    capacity INTEGER NOT NULL DEFAULT 1 CHECK (capacity BETWEEN 0 AND 10),
    active_deliveries INTEGER NOT NULL DEFAULT 0 CHECK (active_deliveries >= 0),
    completed_deliveries INTEGER NOT NULL DEFAULT 0,
    available BOOLEAN NOT NULL DEFAULT FALSE,
    eval_batch_id UUID,
    CONSTRAINT riders_capacity_guard CHECK (active_deliveries <= capacity)
);

CREATE TABLE orders (
    id UUID PRIMARY KEY,
    customer_id UUID NOT NULL REFERENCES users (id),
    restaurant_id UUID NOT NULL REFERENCES restaurants (id),
    status VARCHAR(32) NOT NULL,
    payment_status VARCHAR(32) NOT NULL,
    subtotal_paise INTEGER NOT NULL,
    tax_paise INTEGER NOT NULL,
    delivery_fee_paise INTEGER NOT NULL,
    total_paise INTEGER NOT NULL,
    dest_address VARCHAR(240) NOT NULL,
    dest_lat DOUBLE PRECISION NOT NULL,
    dest_lng DOUBLE PRECISION NOT NULL,
    rider_id UUID REFERENCES riders (id),
    route_id UUID,
    drop_sequence INTEGER,
    eval_batch_id UUID,
    dispatch_not_before TIMESTAMPTZ,
    accepted_at TIMESTAMPTZ,
    ready_at TIMESTAMPTZ,
    picked_up_at TIMESTAMPTZ,
    delivered_at TIMESTAMPTZ,
    cancelled_at TIMESTAMPTZ,
    cancel_reason VARCHAR(240),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE order_items (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES orders (id),
    menu_item_id UUID NOT NULL,
    name VARCHAR(160) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    unit_price_paise INTEGER NOT NULL
);

CREATE TABLE order_events (
    id BIGSERIAL PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES orders (id),
    status VARCHAR(40) NOT NULL,
    note VARCHAR(400),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE idempotency_keys (
    customer_id UUID NOT NULL REFERENCES users (id),
    request_key VARCHAR(128) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    order_id UUID NOT NULL REFERENCES orders (id),
    response_json TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (customer_id, request_key)
);

CREATE TABLE payments (
    order_id UUID PRIMARY KEY REFERENCES orders (id),
    status VARCHAR(32) NOT NULL,
    amount_paise INTEGER NOT NULL,
    event_id VARCHAR(150),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE webhook_events (
    id VARCHAR(150) PRIMARY KEY,
    order_id UUID NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE offers (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES orders (id),
    rider_id UUID NOT NULL REFERENCES riders (id),
    status VARCHAR(20) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX uq_pending_offer_per_order ON offers (order_id) WHERE status = 'PENDING';

CREATE TABLE assignments (
    order_id UUID PRIMARY KEY REFERENCES orders (id),
    rider_id UUID NOT NULL REFERENCES riders (id),
    offer_id UUID NOT NULL UNIQUE REFERENCES offers (id),
    route_id UUID,
    drop_sequence INTEGER,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE dispatch_attempts (
    id BIGSERIAL PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES orders (id),
    rider_id UUID,
    surge BOOLEAN NOT NULL DEFAULT FALSE,
    outcome VARCHAR(40) NOT NULL,
    detail VARCHAR(240),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE outbox (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL,
    published BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_orders_customer ON orders (customer_id, created_at DESC);
CREATE INDEX idx_orders_restaurant ON orders (restaurant_id, created_at DESC);
CREATE INDEX idx_orders_dispatch ON orders (status, dispatch_not_before);
CREATE INDEX idx_offers_rider ON offers (rider_id, status);
CREATE INDEX idx_outbox_unpublished ON outbox (created_at) WHERE published = FALSE;
CREATE INDEX idx_events_order ON order_events (order_id, id);
