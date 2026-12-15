# ShopSphere – E-Commerce Backend Platform

ShopSphere is a production-style REST backend for an online shop, built with **Java 25 and Spring Boot 3.5**. It implements the core of a real storefront:

- customer accounts with role-based access
- a searchable product catalogue
- shopping carts
- inventory that cannot be oversold
- orders with an enforced fulfilment workflow
- simulated payments with idempotency and double-charge protection
- verified-purchase reviews

**PostgreSQL** is the single source of truth. **Redis** sits in front of the catalogue as a cache-aside layer and holds a revoked-token denylist. The application is designed to keep working, uncached, when Redis is unavailable.

The whole system runs on one developer machine: no Docker, no cloud services and no paid APIs. The payment gateway is a deliberate simulation that never accepts or stores card data.

> **Measured, not assumed:** with Redis caching enabled, p95 latency at 800 concurrent users fell by **75–81%** and throughput rose by **29–96%**, depending on the workload. Average latency fell by **22–48%**. See [Performance](#performance) for the method, the full tables and the caveats.

---

## Contents

1. [Highlights](#highlights)
2. [Tech stack](#tech-stack)
3. [Architecture](#architecture)
4. [Domain model](#domain-model)
5. [Key design decisions](#key-design-decisions)
6. [Getting started](#getting-started)
7. [Configuration reference](#configuration-reference)
8. [API overview](#api-overview)
9. [Testing](#testing)
10. [Postman collection](#postman-collection)
11. [Performance](#performance)
12. [Project layout](#project-layout)
13. [Documentation index](#documentation-index)
14. [Known limitations and next steps](#known-limitations-and-next-steps)

---

## Highlights

| Capability | What it means in practice |
|---|---|
| **No overselling** | Checkout locks the affected product rows (`SELECT … FOR UPDATE`) in ascending id order, so concurrent checkouts cannot deadlock. A database `CHECK (stock_quantity >= 0)` is the final safety net. A test with 25 concurrent buyers for 5 units always produces exactly 5 orders. |
| **No double charging** | A partial unique index allows only one in-flight or successful payment per order. An optional `Idempotency-Key` header makes retries safe. 10 concurrent payment attempts on one order produce exactly 1 charge. |
| **Secure sessions** | Short-lived JWT access tokens and rotating, single-use refresh tokens stored only as SHA-256 hashes. Reusing an old refresh token revokes every session of that user, and logout invalidates the access token immediately. |
| **Fast reads** | Cache-aside Redis caching for product detail, listings, search, category pages, popular products and categories. Each cache has its own TTL and is evicted after commit. ETag/304 support saves bandwidth on unchanged resources. |
| **Graceful degradation** | If Redis goes down, cache operations fail fast (500 ms timeouts, commands rejected while disconnected), errors are logged and requests are served from PostgreSQL. An integration test stops Redis mid-test to prove it. |
| **Auditable inventory** | Every stock movement (initial stock, order placed, order cancelled, admin adjustment) writes a ledger row with the resulting stock level. |
| **Order history that never changes** | Order lines snapshot product name, SKU and unit price at checkout, so later catalogue edits never alter past orders. |
| **Consistent API** | One response envelope for success and error, machine-readable error codes, field-level validation messages, and no stack traces in responses. |

## Tech stack

| Area | Choice | Why |
|---|---|---|
| Runtime | Java 25, Spring Boot 3.5.16 | Current LTS JDK; Boot 3.5 brings the Jakarta EE 10 baseline and mature observability |
| Web | Spring MVC, Bean Validation, springdoc-openapi 2.8 | Declarative validation; Swagger UI generated from the code |
| Persistence | PostgreSQL 14+, Spring Data JPA / Hibernate 6, HikariCP | Hibernate runs in `ddl-auto: validate`, so the schema is owned by Flyway, not by the ORM |
| Migrations | Flyway 11 | Versioned schema (`V1`) plus a dev-only seed (`V100`) kept in a separate location |
| Search | `pg_trgm` GIN index | Fast case-insensitive substring search without a separate search engine |
| Cache | Redis via Lettuce, Spring Cache | Typed JSON serializers per cache, versioned key prefix `shopsphere:v1:`, per-cache TTLs |
| Security | Spring Security, jjwt 0.12 (HS256), BCrypt | Stateless auth; the secret comes only from the environment |
| Testing | JUnit 5, Mockito, AssertJ, zonky embedded PostgreSQL, embedded Redis | Real PostgreSQL and Redis in tests without Docker |
| Tooling | Maven wrapper, Postman, JMeter, JDK load generator | Reproducible build, API checks and benchmarks |

## Architecture

```mermaid
flowchart LR
    C[Client / Postman / JMeter] -->|HTTP + JWT| F
    subgraph App[ShopSphere - Spring Boot]
        F[Security filter chain<br/>CORS, rate limit, JWT] --> CT[Controllers<br/>validation, response envelope]
        CT --> S[Services<br/>business rules, transactions]
        S --> CA[Spring Cache<br/>cache-aside]
        S --> R[Repositories<br/>Spring Data JPA]
        S --> PG[PaymentGateway port<br/>SimulatedPaymentGateway]
        S --> EV[CatalogCacheEvictor<br/>after-commit eviction]
    end
    CA <-->|fails open| RD[(Redis)]
    EV --> RD
    F -.->|access-token denylist| RD
    R --> DB[(PostgreSQL<br/>source of truth)]
```

### Request lifecycle

1. **`RateLimitFilter`** applies a fixed-window limit per client IP and path to login, register, refresh and change-password (10 per minute by default). Over the limit, it returns `429` with `Retry-After`.
2. **`JwtAuthenticationFilter`** validates the bearer token's signature, issuer and expiry, checks its `jti` against the Redis denylist, and puts an `AuthenticatedUser` (id, email, roles) into the security context. The database is not queried per request.
3. **URL authorization rules** let anyone read the catalogue, require a login for cart, orders, payments and reviews, and require `ADMIN` for `/api/admin/**` and catalogue writes.
4. The **controller** validates the input (`@Valid`), calls a service and wraps the result in `ApiResponse`.
5. The **service** runs the business rules inside a transaction. Reads go through `@Cacheable`; writes register cache evictions that run only after the transaction commits.
6. **`GlobalExceptionHandler`** maps typed exceptions to HTTP status codes and stable `errorCode` values.

### Package guide (`com.shopsphere`)

| Package | Responsibility |
|---|---|
| `config` | Typed `@ConfigurationProperties` (`AppProperties`), OpenAPI groups, admin bootstrap, PING-based Redis health check |
| `security` | JWT issue and validate, denylist, rate limiting, JSON 401/403 writers, `SecurityConfig` |
| `controller` | 11 thin REST controllers, with no business logic |
| `service` | Auth, users, catalogue (separate read service and write service), cart, orders, reviews, pricing |
| `inventory` | Stock reservation and release, admin adjustments, ledger |
| `payment` | `PaymentGateway` port, simulated adapter, `PaymentService` orchestration |
| `entity` / `repository` | JPA model, Spring Data repositories, Specifications for dynamic filters |
| `dto` / `mapper` | API contract records and explicit mappers. Entities never leave the service layer. |
| `cache` | Cache names, key builders, TTL configuration, error handler, after-commit evictor |
| `exception` | Typed exception hierarchy and the global handler |
| `validation` / `util` | `@StrongPassword`, secure token generation, order numbers, paging helpers, ETags |

## Domain model

There are 13 tables: `users`, `roles`, `user_roles`, `refresh_tokens`, `categories`, `products`, `carts`, `cart_items`, `orders`, `order_items`, `payments`, `product_reviews` and `inventory_transactions`.

```mermaid
erDiagram
    USERS ||--o{ ORDERS : places
    USERS ||--o| CARTS : owns
    CARTS ||--o{ CART_ITEMS : contains
    CATEGORIES ||--o{ PRODUCTS : groups
    PRODUCTS ||--o{ CART_ITEMS : "added as"
    ORDERS ||--|{ ORDER_ITEMS : contains
    PRODUCTS ||--o{ ORDER_ITEMS : "snapshot of"
    ORDERS ||--o{ PAYMENTS : "paid by"
    PRODUCTS ||--o{ PRODUCT_REVIEWS : receives
    USERS ||--o{ PRODUCT_REVIEWS : writes
    PRODUCTS ||--o{ INVENTORY_TRANSACTIONS : "stock ledger"
```

The full diagram with every column and constraint is in [docs/ER-DIAGRAM.md](docs/ER-DIAGRAM.md). The indexes, and the `EXPLAIN ANALYZE` plans that justify them, are in [docs/QUERY-OPTIMIZATION.md](docs/QUERY-OPTIMIZATION.md).

### Order lifecycle

```
PENDING ──► CONFIRMED ──► PROCESSING ──► SHIPPED ──► DELIVERED
   │            │             │
   └────────────┴─────────────┴──────► CANCELLED
```

- A successful payment moves `PENDING` to `CONFIRMED`. An admin cannot confirm an unpaid order.
- Customers may cancel while the order is `PENDING` or `CONFIRMED`; admins may cancel until it ships.
- Cancelling restores stock (with `ORDER_CANCELLED` ledger rows) and refunds a successful payment.
- Any other transition returns `409 INVALID_STATE_TRANSITION`.

## Key design decisions

### Checkout: atomic and deadlock-free

```mermaid
sequenceDiagram
    participant C as Customer
    participant O as OrderService
    participant I as InventoryService
    participant DB as PostgreSQL
    C->>O: POST /api/orders
    O->>DB: BEGIN
    O->>DB: load cart lines
    O->>I: reserve(lines)
    I->>DB: SELECT … FROM products WHERE id IN (…) ORDER BY id FOR UPDATE
    I->>I: re-check status and stock under lock
    I->>DB: UPDATE stock, sold_count + INSERT inventory_transactions
    O->>DB: INSERT order + order_items (price snapshot)
    O->>DB: DELETE cart items
    O->>DB: COMMIT
    O-->>C: 201 Created (PENDING)
    Note over O: after commit, evict the affected product-detail cache entries
```

- The stock check happens **under the row lock**. A cart that was valid when it was filled can still fail at checkout with `409 INSUFFICIENT_STOCK`, and when it does, the whole order rolls back.
- Locking in a fixed order (ascending product id) means two carts that share products can never deadlock.
- `Product` also has a `@Version` column, so a concurrent admin edit cannot silently overwrite a stock change.

### Payments: never hold a database lock across a network call

Payment runs in three steps:

1. **Initiate.** A short transaction locks the order, verifies that it is `PENDING`, checks the idempotency key and inserts an `INITIATED` payment row. The partial unique index `ux_payments_order_active` makes a second concurrent attempt fail here.
2. **Charge.** The gateway call runs **outside any transaction**, so a slow gateway cannot exhaust the connection pool or hold row locks.
3. **Complete.** A second short transaction records `SUCCESS` or `FAILED` and confirms the order. If the order was cancelled while the charge was in flight, the payment is refunded immediately.

Failed attempts can be retried. Replaying the same `Idempotency-Key` returns the original result instead of charging again.

### Caching: cache-aside, evicted after commit

| Cache | Key | TTL | Evicted when |
|---|---|---|---|
| `product` | product id | 10 min | the product, its stock or its rating changes |
| `productList` | filter + page + sort | 2 min | any admin catalogue change |
| `productSearch` | term + filters + page + sort (first pages only) | 2 min | any admin catalogue change |
| `categoryProducts` | category + page + sort | 2 min | any admin catalogue change |
| `popularProducts` | limit | 5 min | any admin catalogue change |
| `categories`, `category` | – / id | 30 min | any category change |

Design choices:

- **Eviction runs after commit** (`TransactionSynchronization.afterCommit`). Evicting inside the transaction would let a concurrent reader re-cache the old row before the commit.
- **Order-driven stock changes evict only the product-detail entry.** Listings may show slightly stale stock for at most 2 minutes. That is safe, because the authoritative check always happens under a row lock at checkout.
- **Cached values are immutable DTO records, never JPA entities.** Each cache uses a typed JSON serializer, and keys carry a version prefix (`shopsphere:v1:`), so a change to a DTO's shape can be rolled out by bumping the prefix.
- **Clearing a cache uses `SCAN` in batches, not `KEYS`,** so it never blocks Redis.
- **Redis is optional at runtime.** `LoggingCacheErrorHandler` turns cache failures into misses, and Lettuce rejects commands while disconnected instead of queueing them.
- **`CACHE_ENABLED=false`** swaps in a `NoOpCacheManager`. This is the switch used for the A/B benchmark.

### Security model

| Topic | How it is handled |
|---|---|
| Passwords | BCrypt (cost 10). `@StrongPassword` requires 8–72 characters with upper case, lower case, a digit and a symbol. 72 is BCrypt's input limit. |
| Access tokens | HS256 JWT, 15 min. They carry `sub`, `email`, `roles` and a unique `jti`. The secret must be base64 of at least 32 bytes, or the app refuses to start. |
| Refresh tokens | 384-bit random (48 bytes), opaque, 7 days, stored only as SHA-256. They rotate on every use; reusing one revokes every token of that user (theft detection). |
| Logout | Revokes the refresh token (or all of them) and denylists the access token's `jti` in Redis until it expires. |
| Password change, deactivation | Revokes all refresh tokens. A deactivated account cannot log in (`403 ACCOUNT_DISABLED`). |
| Authorization | URL rules plus ownership checks in the services. Another user's cart, order, payment or review returns **404, not 403**, so its existence isn't revealed. |
| Brute force | Per-IP, per-path rate limit on auth endpoints. |
| Secrets | Nothing is hard-coded. Configuration comes from environment variables or a git-ignored `.env`. The admin account is created from `ADMIN_EMAIL` and `ADMIN_PASSWORD` only when both are set. |
| Data exposure | DTOs whitelist the fields returned. Error responses never include stack traces or SQL. Payments accept no card data. |

## Getting started

### Prerequisites

JDK 25, PostgreSQL 14+ and Redis 5+. Maven is not needed: the wrapper downloads it. Per-OS install steps, including Redis on Windows via Memurai or WSL, are in **[docs/INSTALLATION.md](docs/INSTALLATION.md)**.

### 1. Create the database

```sql
CREATE USER shopsphere WITH PASSWORD 'choose-a-password';
CREATE DATABASE shopsphere OWNER shopsphere;
\c shopsphere
CREATE EXTENSION IF NOT EXISTS pg_trgm;
```

### 2. Configure

```bash
cp .env.example .env
```

In `.env`, set at least `DB_USERNAME`, `DB_PASSWORD`, a fresh `JWT_SECRET` (`openssl rand -base64 48`), `ADMIN_EMAIL` and `ADMIN_PASSWORD`. The placeholder secret in `.env.example` intentionally fails validation, so the app will not start until you replace it.

### 3. Run

```bash
./mvnw spring-boot:run                          # Windows: .\mvnw.cmd spring-boot:run
# or
./mvnw clean package && java -jar target/shopsphere-1.0.0.jar
```

On first start, Flyway creates the schema and, in the default `dev` profile, seeds 8 categories and 10,015 products.

| URL | Purpose |
|---|---|
| http://localhost:8080/swagger-ui.html | Interactive API docs (groups: all, storefront, admin) |
| http://localhost:8080/v3/api-docs | OpenAPI JSON |
| http://localhost:8080/actuator/health | Liveness, including database and Redis status |

### 4. Try it

```bash
# Register: returns accessToken and refreshToken
curl -s -X POST localhost:8080/api/auth/register -H "Content-Type: application/json" \
  -d '{"email":"jane@example.com","password":"Str0ng!Passw0rd","firstName":"Jane","lastName":"Doe"}'

TOKEN=<data.accessToken from the response>

# Browse and search (public, cached)
curl -s "localhost:8080/api/products?sortBy=POPULARITY&size=5"
curl -s "localhost:8080/api/products/search?q=coffee&size=5"

# Add to cart, check out, pay (simulated)
curl -s -X POST localhost:8080/api/cart/items -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" -d '{"productId":15,"quantity":2}'
curl -s -X POST localhost:8080/api/orders -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" -d '{"shippingAddress":"221B Baker Street, London NW1 6XE"}'
curl -s -X POST localhost:8080/api/payments -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" -H "Idempotency-Key: order-1-attempt-1" \
  -d '{"orderId":1,"method":"UPI","simulateOutcome":"SUCCESS"}'

# Order history
curl -s localhost:8080/api/orders/history -H "Authorization: Bearer $TOKEN"
```

Every response uses the same envelope:

```json
{ "success": true, "message": "Order placed successfully", "data": { "...": "..." }, "timestamp": "2026-12-15T10:00:00" }
```

Errors use the same envelope, with an error object in `data`:

```json
{ "success": false, "message": "Insufficient stock for product ELEC-AUR-X1: requested 5, available 2",
  "data": { "status": 409, "errorCode": "INSUFFICIENT_STOCK", "path": "/api/orders", "fieldErrors": {} },
  "timestamp": "2026-12-15T10:00:00" }
```

## Configuration reference

All settings are environment variables. For local use, put them in `.env`; real environment variables take precedence over it.

| Variable | Default | Purpose |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/shopsphere` | JDBC URL |
| `DB_USERNAME`, `DB_PASSWORD` | – (required) | Database credentials |
| `DB_POOL_MAX_SIZE`, `DB_POOL_MIN_IDLE` | 30, 10 | HikariCP pool (40/40 in `perf`) |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` | `localhost`, 6379, empty | Redis connection |
| `JWT_SECRET` | – (required) | Base64, at least 32 bytes |
| `JWT_ACCESS_TOKEN_TTL`, `JWT_REFRESH_TOKEN_TTL` | `15m`, `7d` | Token lifetimes |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | empty | Bootstrap admin, created at startup if missing |
| `CACHE_ENABLED` | `true` | `false` disables all application caching |
| `CACHE_TTL_PRODUCT` | `10m` | TTL for the product-detail cache |
| `CACHE_TTL_PRODUCT_LIST`, `CACHE_TTL_PRODUCT_SEARCH`, `CACHE_TTL_CATEGORY_PRODUCTS` | `2m` | TTLs for the listing caches |
| `CACHE_TTL_POPULAR` | `5m` | TTL for popular products |
| `CACHE_TTL_CATEGORIES` | `30m` | TTL for the category caches |
| `RATE_LIMIT_ENABLED`, `RATE_LIMIT_MAX_REQUESTS`, `RATE_LIMIT_WINDOW` | `true`, 10, `1m` | Auth endpoint rate limiting |
| `ORDER_TAX_RATE`, `ORDER_SHIPPING_FEE`, `ORDER_FREE_SHIPPING_THRESHOLD` | 0.08, 9.99, 100.00 | Order pricing |
| `ORDER_MAX_QUANTITY_PER_ITEM` | 100 | Per-line quantity cap |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:3000,http://localhost:5173` | Allowed browser origins |
| `SERVER_PORT` | 8080 | HTTP port |
| `TOMCAT_MAX_THREADS`, `TOMCAT_ACCEPT_COUNT` | 200, 500 | Tomcat thread pool and accept queue (400 threads in `perf`) |
| `VIRTUAL_THREADS_ENABLED` | `false` | Serve requests on virtual threads |
| `SQL_LOG_LEVEL` | `INFO` | `DEBUG` logs every SQL statement (`dev` profile) |

### Profiles

| Profile | Use |
|---|---|
| `dev` (default) | Local development. Adds the sample-data seed and debug logging for `com.shopsphere`. |
| `perf` | Combine with `dev` for load tests. Disables auth rate limiting, enlarges the pools and reduces logging. |
| `test` | Used automatically by the test suite: embedded PostgreSQL and Redis with test-only settings. |
| any other, e.g. `prod` | Schema only, no seed data. |

## API overview

| Area | Endpoints | Access |
|---|---|---|
| Auth | `POST /api/auth/register`, `/login`, `/refresh`, `/logout` | public (logout: user) |
| Profile | `GET/PUT /api/users/profile`, `PUT /api/users/change-password` | user |
| Categories | `GET /api/categories`, `GET /api/categories/{id}` | public |
| | `POST`, `PUT /{id}`, `DELETE /{id}` | admin |
| Products | `GET /api/products` (filter, sort, page), `/search?q=`, `/category/{id}`, `/popular`, `/{id}` | public |
| | `POST`, `PUT /{id}`, `DELETE /{id}` (soft delete) | admin |
| Reviews | `GET /api/products/{id}/reviews` | public |
| | `POST /api/products/{id}/reviews`, `PUT/DELETE /api/reviews/{id}` | verified purchaser / author |
| Cart | `GET /api/cart`, `POST /api/cart/items`, `PUT/DELETE /api/cart/items/{id}`, `DELETE /api/cart/clear` | user |
| Orders | `POST /api/orders`, `GET /api/orders`, `/history`, `/{id}`, `PUT /api/orders/{id}/cancel` | user (own orders) |
| Payments | `POST /api/payments`, `GET /api/payments/{id}`, `GET /api/payments/order/{orderId}` | user (own orders) |
| Admin | `PUT /api/admin/orders/{id}/status` | admin |
| | `GET /api/admin/users`, `PUT /api/admin/users/{id}/status` | admin |
| | `POST /api/admin/inventory/products/{id}/adjustments`, `GET …/transactions` | admin |

The full reference, with request bodies, rules and **every error code**, is in **[docs/API.md](docs/API.md)**. Swagger UI is always current with the code.

## Testing

```bash
./mvnw test          # 86 tests, all passing
```

The suite needs **no Docker and no locally installed database**. Integration tests start a real PostgreSQL 14 (zonky embedded-postgres) and a real Redis server process on free ports, then boot the full application on a random port and call it over HTTP.

**Unit tests (55):** business rules in isolation, with Mockito.

| Class | Covers |
|---|---|
| `PricingServiceTest` | tax, shipping and free-shipping threshold, half-up rounding to cents |
| `DomainRulesTest` | order state machine, customer-cancellable states, password strength rules (including the 72-byte BCrypt limit), cache-key normalisation |
| `JwtServiceTest` | claim round-trip, expiry, wrong key and tampering, weak-secret rejection at startup |
| `InventoryServiceTest` | locking in id order, no side effects on insufficient stock, inactive products, stock release, adjustment guards |
| `OrderServiceTest` | price snapshots and totals, empty cart, cancellation with stock restore and refund, ownership, admin transitions requiring payment |
| `PaymentServiceTest` | success, decline, gateway exceptions, duplicate payments, idempotent replay and key misuse, refund when an order is cancelled mid-charge |
| `CartServiceTest` | merge on re-add, stock and quantity caps, inactive products, lines that became unavailable |
| `AuthServiceTest` | email normalisation, duplicates, uniform login failure, disabled accounts, logout revocation and denylisting |
| `CacheAndRateLimitTest` | eviction deferred until after commit, swallowed eviction failures, rate-limit window and reset |

**Integration tests (31):**

| Class | Covers |
|---|---|
| `AuthIT` (10) | register, duplicates, validation, 401/403, refresh rotation and reuse detection, logout denylist, password change, deactivation |
| `CatalogIT` (8) | admin CRUD, visibility of inactive products, search, filter, sort and paging, cache population and eviction, ETag 304, category lifecycle, negative-stock guard |
| `OrderFlowIT` (5) | cart totals, full lifecycle (order → pay → ship → deliver → review), cancellation with stock restore and refund, checkout race with stock changes |
| `ConcurrentCheckoutIT` (2) | 25 parallel buyers for 5 units: exactly 5 orders, stock 0, ledger reconciles. 10 parallel payments: exactly 1 charge. |
| `RedisOutageIT` (1) | Redis is stopped mid-test; catalogue and checkout keep working and respond quickly |
| `InfrastructureIT` (4) | migrations and reference data, Redis reachability, public health and docs, 404 envelope |
| `SeedDataIT` (1) | the `dev` seed migration applies cleanly (10,015 products) |

The packaged jar was also smoke-tested end to end against a standalone PostgreSQL and Redis, using the same flows as the Postman collection.

## Postman collection

[`postman/ShopSphere.postman_collection.json`](postman/ShopSphere.postman_collection.json) plus the `ShopSphere Local` environment contain **96 requests in 9 folders**, ordered so that the Collection Runner can execute them top to bottom.

- Ids and tokens flow between requests through collection variables.
- Every request asserts its HTTP status and, for errors, its `errorCode`.
- Emails, SKUs and category names are generated per run, so the collection can be re-run.

The negative cases covered:

- **Auth:** missing or tampered token, wrong password, duplicate email, weak password, refresh-token reuse, token use after logout, deactivated account
- **Authorization:** customer calling admin endpoints
- **Validation:** bad email, negative price, invalid quantity, short address, invalid rating, unknown sort field
- **Business rules:** empty-cart checkout, stock exceeded in the cart, stock gone at checkout, stock adjustment below zero, duplicate review, review without purchase
- **Payments:** simulated failure, duplicate payment, idempotent replay, paying a cancelled order
- **Workflow:** confirming an unpaid order, customer cancelling a processing order, `SHIPPED → PENDING`

Set `adminEmail` and `adminPassword` in the environment to match your `.env` before running.

## Performance

Caching was evaluated with an **interleaved A/B test**. Two instances of the same jar ran against the same PostgreSQL and Redis, one with `CACHE_ENABLED=true` and one with `false`. The test alternated between them at every concurrency level, for two rounds, so both variants saw the same machine conditions.

Setup: one laptop (Intel i5-12500H, 16 threads, 15.7 GB, AC power), with the load generator on the same machine. Each run had 15 s of warm-up and 30 s of measurement, with no think time. All 32 runs completed with 0 errors.

**At 800 concurrent users:**

| Workload | Avg latency on / off | p95 on / off | p99 on / off | Throughput on / off |
|---|---|---|---|---|
| Product detail | 70.5 / 90.6 ms (−22%) | 82.9 / 334.8 ms (**−75%**) | 94.8 / 814.4 ms (−88%) | 11,350 / 8,830 req/s (+29%) |
| Browse mix (detail, listing, search, popular) | 80.4 / 153.2 ms (−48%) | 101.2 / 521.0 ms (**−81%**) | 127.8 / 1,201 ms (−89%) | 9,956 / 5,252 req/s (+90%) |

How to read this:

- The original target of about 72% lower latency was **reproduced for p95 latency (75–81%)** but **not for average latency (22–48%)**.
- Most of the benefit is in the tail: without the cache, requests queue for database connections and p99 reaches 0.8–1.2 s; with it, p99 stays under 130 ms.
- Average-latency gains were limited because the app, the databases and the load generator all competed for the same CPU.

The 100/300/500-user results, the raw CSVs, the discarded runs (including one invalidated because the laptop was on battery) and the step-by-step instructions to reproduce everything are in **[docs/PERFORMANCE.md](docs/PERFORMANCE.md)**.

Two load tools are included:

| Tool | Status |
|---|---|
| JMeter plan [`perf/jmeter/shopsphere-load-test.jmx`](perf/jmeter/shopsphere-load-test.jmx) (auth, listing, search, detail, cart, order and mixed scenarios) with run scripts | not yet executed in JMeter |
| Dependency-free JDK load generator [`perf/loadgen/LoadGen.java`](perf/loadgen/LoadGen.java), with [`perf/run-ab.sh`](perf/run-ab.sh) | produced the numbers above |

## Project layout

```
.
├── src/main/java/com/shopsphere/     application code (see Package guide)
├── src/main/resources/
│   ├── application.yml               shared configuration (everything env-driven)
│   ├── application-dev.yml           dev profile: seed data, debug logging
│   ├── application-perf.yml          load-test profile
│   ├── db/migration/V1__…sql         schema, constraints, indexes
│   └── db/seed/V100__…sql            dev-only sample catalogue (10,015 products)
├── src/test/java/com/shopsphere/
│   ├── unit/                         Mockito unit tests
│   ├── integration/                  full-stack tests over HTTP
│   └── support/                      embedded PostgreSQL/Redis bootstrap, HTTP helpers
├── docs/                             installation, API, ER diagram, query optimization, performance, sql/
├── postman/                          collection + local environment
├── perf/
│   ├── jmeter/                       JMeter plan + run scripts (sh/ps1)
│   ├── loadgen/LoadGen.java          JDK load generator
│   ├── run-ab.sh, run-loadgen.sh     benchmark drivers
│   └── results/                      raw CSV results
├── .env.example                      configuration template (copy to .env, never commit .env)
└── mvnw, mvnw.cmd                    Maven wrapper
```

## Documentation index

| Document | Contents |
|---|---|
| [docs/INSTALLATION.md](docs/INSTALLATION.md) | Windows, macOS and Linux setup, database creation, configuration, troubleshooting |
| [docs/API.md](docs/API.md) | Endpoint reference, access rules, pagination, ETags, rate limits, error codes |
| [docs/ER-DIAGRAM.md](docs/ER-DIAGRAM.md) | Full entity-relationship diagram and integrity rules |
| [docs/QUERY-OPTIMIZATION.md](docs/QUERY-OPTIMIZATION.md) | Indexes and real `EXPLAIN ANALYZE` plans |
| [docs/PERFORMANCE.md](docs/PERFORMANCE.md) | Benchmark methodology, full results, caveats, how to reproduce |
| [docs/sql/explain-analyze.sql](docs/sql/explain-analyze.sql) | Re-runnable query-plan script |

## Known limitations and next steps

- **Payments are simulated.** A real provider would plug in behind the `PaymentGateway` interface, with webhooks for asynchronous confirmation.
- **Rate limiting is in-memory and per instance.** Running several instances would need a shared store, such as Redis or a gateway-level limiter.
- **Carts don't reserve stock.** Stock is guaranteed only at checkout, which is a deliberate trade-off to avoid holding inventory for abandoned carts.
- **Not yet measured:** write-heavy and checkout throughput under load, the JMeter scenarios, and a load generator on a separate machine.
- **Swagger UI screenshots** are not in the repository; start the app and open `/swagger-ui.html` to see the docs.
- Possible extensions: email verification and password reset, product images via object storage, order event notifications, and Micrometer/Prometheus dashboards.
