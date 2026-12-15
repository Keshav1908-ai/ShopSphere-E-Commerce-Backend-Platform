-- =====================================================================
-- ShopSphere - initial schema
-- All monetary values are NUMERIC(12,2); all timestamps are TIMESTAMPTZ.
-- =====================================================================

-- Trigram index support for case-insensitive substring product search (ILIKE '%term%').
-- pg_trgm is a "trusted" extension (PostgreSQL 13+), so a database owner can create it.
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- ---------------------------------------------------------------------
-- Users, roles and authentication
-- ---------------------------------------------------------------------
CREATE TABLE roles (
    id   BIGSERIAL PRIMARY KEY,
    name VARCHAR(30) NOT NULL,
    CONSTRAINT uk_roles_name UNIQUE (name)
);

CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    email         VARCHAR(255) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    first_name    VARCHAR(100) NOT NULL,
    last_name     VARCHAR(100) NOT NULL,
    phone         VARCHAR(20),
    active        BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- emails are normalised to lower case by the application; the constraint also backs the login lookup
    CONSTRAINT uk_users_email UNIQUE (email),
    CONSTRAINT ck_users_email_lowercase CHECK (email = lower(email))
);

CREATE TABLE user_roles (
    user_id BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role_id BIGINT NOT NULL REFERENCES roles (id) ON DELETE RESTRICT,
    PRIMARY KEY (user_id, role_id)
);

CREATE TABLE refresh_tokens (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    -- SHA-256 hex digest of the opaque token; the raw token is never stored
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked    BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_refresh_tokens_hash UNIQUE (token_hash)
);
CREATE INDEX idx_refresh_tokens_user ON refresh_tokens (user_id);

-- ---------------------------------------------------------------------
-- Catalogue
-- ---------------------------------------------------------------------
CREATE TABLE categories (
    id          BIGSERIAL PRIMARY KEY,
    name        VARCHAR(100) NOT NULL,
    description TEXT,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uk_categories_name_ci ON categories (lower(name));

CREATE TABLE products (
    id             BIGSERIAL PRIMARY KEY,
    name           VARCHAR(200)   NOT NULL,
    description    TEXT,
    sku            VARCHAR(64)    NOT NULL,
    price          NUMERIC(12, 2) NOT NULL,
    category_id    BIGINT         NOT NULL REFERENCES categories (id) ON DELETE RESTRICT,
    stock_quantity INTEGER        NOT NULL DEFAULT 0,
    image_url      VARCHAR(500),
    status         VARCHAR(20)    NOT NULL DEFAULT 'ACTIVE',
    sold_count     INTEGER        NOT NULL DEFAULT 0,
    average_rating NUMERIC(3, 2)  NOT NULL DEFAULT 0,
    review_count   INTEGER        NOT NULL DEFAULT 0,
    version        BIGINT         NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT uk_products_sku UNIQUE (sku),
    CONSTRAINT ck_products_price CHECK (price >= 0),
    -- last line of defence against overselling: stock can never go negative
    CONSTRAINT ck_products_stock CHECK (stock_quantity >= 0),
    CONSTRAINT ck_products_status CHECK (status IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT ck_products_sold_count CHECK (sold_count >= 0),
    CONSTRAINT ck_products_rating CHECK (average_rating BETWEEN 0 AND 5),
    CONSTRAINT ck_products_review_count CHECK (review_count >= 0)
);
-- category listing: WHERE category_id = ? AND status = 'ACTIVE'
CREATE INDEX idx_products_category_status ON products (category_id, status);
-- price range filtering / sorting
CREATE INDEX idx_products_status_price ON products (status, price);
-- "popular products": ORDER BY sold_count DESC on active products
CREATE INDEX idx_products_status_sold ON products (status, sold_count DESC);
-- substring search on name: lower(name) LIKE '%term%'
CREATE INDEX idx_products_name_trgm ON products USING gin (lower(name) gin_trgm_ops);

-- ---------------------------------------------------------------------
-- Shopping cart
-- ---------------------------------------------------------------------
CREATE TABLE carts (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_carts_user UNIQUE (user_id)
);

CREATE TABLE cart_items (
    id         BIGSERIAL PRIMARY KEY,
    cart_id    BIGINT      NOT NULL REFERENCES carts (id) ON DELETE CASCADE,
    product_id BIGINT      NOT NULL REFERENCES products (id) ON DELETE CASCADE,
    quantity   INTEGER     NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_cart_items_quantity CHECK (quantity > 0),
    -- one line per product per cart; the leading cart_id column also serves cart lookups
    CONSTRAINT uk_cart_items_cart_product UNIQUE (cart_id, product_id)
);

-- ---------------------------------------------------------------------
-- Orders and payments
-- ---------------------------------------------------------------------
CREATE TABLE orders (
    id               BIGSERIAL PRIMARY KEY,
    order_number     VARCHAR(40)    NOT NULL,
    user_id          BIGINT         NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    status           VARCHAR(20)    NOT NULL,
    subtotal         NUMERIC(12, 2) NOT NULL,
    tax_amount       NUMERIC(12, 2) NOT NULL,
    shipping_fee     NUMERIC(12, 2) NOT NULL,
    total_amount     NUMERIC(12, 2) NOT NULL,
    shipping_address VARCHAR(500)   NOT NULL,
    cancel_reason    VARCHAR(500),
    version          BIGINT         NOT NULL DEFAULT 0,
    created_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT uk_orders_number UNIQUE (order_number),
    CONSTRAINT ck_orders_status CHECK (status IN ('PENDING', 'CONFIRMED', 'PROCESSING', 'SHIPPED', 'DELIVERED', 'CANCELLED')),
    CONSTRAINT ck_orders_amounts CHECK (subtotal >= 0 AND tax_amount >= 0 AND shipping_fee >= 0 AND total_amount >= 0)
);
-- "my orders, newest first" - the most frequent order query
CREATE INDEX idx_orders_user_created ON orders (user_id, created_at DESC);
-- admin listings / reporting by date
CREATE INDEX idx_orders_created ON orders (created_at DESC);
CREATE INDEX idx_orders_status ON orders (status);

CREATE TABLE order_items (
    id           BIGSERIAL PRIMARY KEY,
    order_id     BIGINT         NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    product_id   BIGINT         NOT NULL REFERENCES products (id) ON DELETE RESTRICT,
    -- snapshot of the product at purchase time
    product_name VARCHAR(200)   NOT NULL,
    sku          VARCHAR(64)    NOT NULL,
    unit_price   NUMERIC(12, 2) NOT NULL,
    quantity     INTEGER        NOT NULL,
    line_total   NUMERIC(12, 2) NOT NULL,
    CONSTRAINT ck_order_items_quantity CHECK (quantity > 0),
    CONSTRAINT ck_order_items_amounts CHECK (unit_price >= 0 AND line_total >= 0)
);
CREATE INDEX idx_order_items_order ON order_items (order_id);
-- review eligibility check: "has this user bought this product?"
CREATE INDEX idx_order_items_product ON order_items (product_id);

CREATE TABLE payments (
    id              BIGSERIAL PRIMARY KEY,
    order_id        BIGINT         NOT NULL REFERENCES orders (id) ON DELETE RESTRICT,
    transaction_id  VARCHAR(64)    NOT NULL,
    idempotency_key VARCHAR(100),
    amount          NUMERIC(12, 2) NOT NULL,
    status          VARCHAR(20)    NOT NULL,
    method          VARCHAR(30)    NOT NULL,
    failure_reason  VARCHAR(500),
    created_at      TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ    NOT NULL DEFAULT now(),
    CONSTRAINT uk_payments_transaction UNIQUE (transaction_id),
    CONSTRAINT uk_payments_idempotency_key UNIQUE (idempotency_key),
    CONSTRAINT ck_payments_status CHECK (status IN ('INITIATED', 'SUCCESS', 'FAILED', 'REFUNDED')),
    CONSTRAINT ck_payments_amount CHECK (amount >= 0)
);
CREATE INDEX idx_payments_order ON payments (order_id);
-- Database-level guarantee against duplicate charging: at most one in-flight or successful
-- payment per order. FAILED and REFUNDED attempts may repeat.
CREATE UNIQUE INDEX ux_payments_order_active ON payments (order_id) WHERE status IN ('INITIATED', 'SUCCESS');

-- ---------------------------------------------------------------------
-- Reviews
-- ---------------------------------------------------------------------
CREATE TABLE product_reviews (
    id         BIGSERIAL PRIMARY KEY,
    product_id BIGINT       NOT NULL REFERENCES products (id) ON DELETE CASCADE,
    user_id    BIGINT       NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    rating     INTEGER      NOT NULL,
    title      VARCHAR(150),
    comment    TEXT,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_product_reviews_rating CHECK (rating BETWEEN 1 AND 5),
    -- one review per customer per product
    CONSTRAINT uk_product_reviews_product_user UNIQUE (product_id, user_id)
);
CREATE INDEX idx_product_reviews_product_created ON product_reviews (product_id, created_at DESC);

-- ---------------------------------------------------------------------
-- Inventory audit trail
-- ---------------------------------------------------------------------
CREATE TABLE inventory_transactions (
    id              BIGSERIAL PRIMARY KEY,
    product_id      BIGINT       NOT NULL REFERENCES products (id) ON DELETE CASCADE,
    quantity_change INTEGER      NOT NULL,
    stock_after     INTEGER      NOT NULL,
    type            VARCHAR(30)  NOT NULL,
    reference       VARCHAR(100),
    note            VARCHAR(500),
    performed_by    BIGINT REFERENCES users (id) ON DELETE SET NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_inventory_tx_type CHECK (type IN ('INITIAL_STOCK', 'ORDER_PLACED', 'ORDER_CANCELLED', 'ADMIN_ADJUSTMENT')),
    CONSTRAINT ck_inventory_tx_change CHECK (quantity_change <> 0 OR type = 'INITIAL_STOCK'),
    CONSTRAINT ck_inventory_tx_stock_after CHECK (stock_after >= 0)
);
CREATE INDEX idx_inventory_tx_product_created ON inventory_transactions (product_id, created_at DESC);

-- ---------------------------------------------------------------------
-- Reference data required by the application
-- ---------------------------------------------------------------------
INSERT INTO roles (name) VALUES ('CUSTOMER'), ('ADMIN');
