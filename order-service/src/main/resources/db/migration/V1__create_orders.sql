-- Flyway migration. RULES:
--  1. Never edit a migration that already ran anywhere. Add V2__..., V3__... instead.
--  2. Make changes backward compatible (expand -> migrate -> contract), because during a
--     rolling deploy OLD and NEW pods run against the SAME schema at the same time.

CREATE TABLE orders (
    id               UUID           PRIMARY KEY,
    customer_id      VARCHAR(64)    NOT NULL,
    idempotency_key  VARCHAR(64)    NOT NULL UNIQUE,
    status           VARCHAR(16)    NOT NULL,
    total            NUMERIC(12, 2) NOT NULL CHECK (total >= 0),
    reservation_id   BIGINT,
    version          BIGINT         NOT NULL DEFAULT 0,
    created_at       TIMESTAMPTZ    NOT NULL
);

-- Composite index matches the query "orders of a customer, newest first".
CREATE INDEX idx_orders_customer_created ON orders (customer_id, created_at DESC);

CREATE TABLE order_lines (
    id          BIGSERIAL      PRIMARY KEY,
    order_id    UUID           NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    sku         VARCHAR(32)    NOT NULL,
    quantity    INT            NOT NULL CHECK (quantity > 0),
    unit_price  NUMERIC(12, 2) NOT NULL
);

-- Postgres does not index foreign keys automatically.
CREATE INDEX idx_order_lines_order_id ON order_lines (order_id);
