# Entity-Relationship Diagram

The schema is owned by Flyway: [`V1__initial_schema.sql`](../src/main/resources/db/migration/V1__initial_schema.sql). Hibernate runs with `ddl-auto: validate`, so it checks the entities against this schema but never changes it. GitHub renders the Mermaid diagram below.

```mermaid
erDiagram
    USERS ||--o{ USER_ROLES : has
    ROLES ||--o{ USER_ROLES : "granted to"
    USERS ||--o{ REFRESH_TOKENS : owns
    USERS ||--o| CARTS : owns
    CARTS ||--o{ CART_ITEMS : contains
    PRODUCTS ||--o{ CART_ITEMS : "added as"
    CATEGORIES ||--o{ PRODUCTS : groups
    USERS ||--o{ ORDERS : places
    ORDERS ||--|{ ORDER_ITEMS : contains
    PRODUCTS ||--o{ ORDER_ITEMS : "snapshot of"
    ORDERS ||--o{ PAYMENTS : "paid by"
    PRODUCTS ||--o{ PRODUCT_REVIEWS : receives
    USERS ||--o{ PRODUCT_REVIEWS : writes
    PRODUCTS ||--o{ INVENTORY_TRANSACTIONS : "stock history"
    USERS |o--o{ INVENTORY_TRANSACTIONS : "performed by"

    USERS {
        bigint id PK
        varchar email UK "lower-case enforced"
        varchar password_hash "BCrypt"
        varchar first_name
        varchar last_name
        varchar phone
        boolean active
        timestamptz created_at
        timestamptz updated_at
    }
    ROLES {
        bigint id PK
        varchar name UK "CUSTOMER | ADMIN"
    }
    USER_ROLES {
        bigint user_id PK,FK
        bigint role_id PK,FK
    }
    REFRESH_TOKENS {
        bigint id PK
        bigint user_id FK
        varchar token_hash UK "SHA-256, raw token never stored"
        timestamptz expires_at
        boolean revoked
    }
    CATEGORIES {
        bigint id PK
        varchar name UK "case-insensitive"
        text description
    }
    PRODUCTS {
        bigint id PK
        varchar name
        text description
        varchar sku UK
        numeric price "CHECK >= 0"
        bigint category_id FK
        int stock_quantity "CHECK >= 0"
        varchar image_url
        varchar status "ACTIVE | INACTIVE"
        int sold_count
        numeric average_rating
        int review_count
        bigint version "optimistic lock"
    }
    CARTS {
        bigint id PK
        bigint user_id FK,UK
    }
    CART_ITEMS {
        bigint id PK
        bigint cart_id FK
        bigint product_id FK
        int quantity "CHECK > 0"
    }
    ORDERS {
        bigint id PK
        varchar order_number UK
        bigint user_id FK
        varchar status "state machine"
        numeric subtotal
        numeric tax_amount
        numeric shipping_fee
        numeric total_amount
        varchar shipping_address
        varchar cancel_reason
        bigint version
    }
    ORDER_ITEMS {
        bigint id PK
        bigint order_id FK
        bigint product_id FK
        varchar product_name "snapshot"
        varchar sku "snapshot"
        numeric unit_price "snapshot"
        int quantity
        numeric line_total
    }
    PAYMENTS {
        bigint id PK
        bigint order_id FK
        varchar transaction_id UK
        varchar idempotency_key UK
        numeric amount
        varchar status "INITIATED | SUCCESS | FAILED | REFUNDED"
        varchar method
        varchar failure_reason
    }
    PRODUCT_REVIEWS {
        bigint id PK
        bigint product_id FK
        bigint user_id FK
        int rating "1-5"
        varchar title
        text comment
    }
    INVENTORY_TRANSACTIONS {
        bigint id PK
        bigint product_id FK
        int quantity_change
        int stock_after "CHECK >= 0"
        varchar type "INITIAL_STOCK | ORDER_PLACED | ORDER_CANCELLED | ADMIN_ADJUSTMENT"
        varchar reference
        varchar note
        bigint performed_by FK
    }
```

## Design notes

| Concern | How the schema handles it |
|---|---|
| Overselling | `ck_products_stock CHECK (stock_quantity >= 0)` is the last line of defence. The application locks products with `SELECT ... FOR UPDATE` in ascending id order before decrementing stock. |
| Price changes after purchase | `order_items` copies the product name, SKU and unit price at checkout, so order history never changes when the catalogue does. |
| Double charging | The partial unique index `ux_payments_order_active ON payments(order_id) WHERE status IN ('INITIATED','SUCCESS')` allows any number of failed attempts but at most one in-flight or successful payment per order. `idempotency_key` is unique. |
| One review per customer | `uk_product_reviews_product_user (product_id, user_id)`. |
| One cart per user | `uk_carts_user (user_id)`; `uk_cart_items_cart_product` merges repeated adds into one line. |
| Stock audit | Every stock movement writes an `inventory_transactions` row with `stock_after`, so the current stock can be reconciled with its history. |
| Refresh-token theft | Only the SHA-256 hash of a refresh token is stored. Tokens rotate on every use, and reusing a rotated token revokes all of that user's tokens. |
| Referential integrity | `ON DELETE RESTRICT` protects orders, payments and categories that are still referenced. Products are soft-deleted (`status = INACTIVE`) instead of removed. |
| Email uniqueness | `ck_users_email_lowercase` plus `uk_users_email`: emails are normalised to lower case before they are stored. |

Indexes and the query plans that justify them are covered in [QUERY-OPTIMIZATION.md](QUERY-OPTIMIZATION.md).
