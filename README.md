# ShopSphere – E-Commerce Backend Platform

ShopSphere is a Spring Boot REST backend for an online shop. It covers:

- accounts and roles
- a product catalogue with search
- carts
- inventory with concurrency-safe stock control
- orders with a validated status workflow
- simulated payments
- reviews and ratings

PostgreSQL is the system of record. Redis provides cache-aside caching for catalogue reads and a token denylist. The app degrades gracefully when Redis is unavailable.

Everything runs locally. The project uses no Docker, no cloud services and no paid APIs, and the payment gateway is a simulation that never handles real card data.

## Tech stack

| Area | Choice |
|---|---|
| Language / framework | Java 25, Spring Boot 3.5 (Web, Data JPA, Security, Validation, Cache, Actuator) |
| Database | PostgreSQL 14+, Flyway migrations, Hibernate in `validate` mode, HikariCP |
| Cache | Redis (Lettuce), Spring Cache with typed JSON serializers and per-cache TTLs |
| Security | Spring Security, stateless JWT (jjwt, HS256), BCrypt, rotating refresh tokens |
| API docs | springdoc-openapi (Swagger UI) |
| Tests | JUnit 5, Mockito, AssertJ; embedded PostgreSQL (zonky) and embedded Redis, so no Docker is needed |
| Tooling | Maven wrapper, Postman collection, JMeter test plan, JDK load generator |

## Architecture

```mermaid
flowchart LR
    C[Client / Postman / JMeter] -->|HTTP + JWT| F
    subgraph App[ShopSphere - Spring Boot]
        F[Security filters<br/>JWT, rate limit, CORS] --> CT[Controllers<br/>validation, envelope]
        CT --> S[Services<br/>business rules, transactions]
        S --> CA[Spring Cache<br/>cache-aside]
        S --> R[Repositories<br/>Spring Data JPA]
        S --> PG[PaymentGateway port<br/>SimulatedPaymentGateway]
    end
    CA <-->|optional, fails open| RD[(Redis)]
    R --> DB[(PostgreSQL<br/>source of truth)]
    F -.->|access-token denylist| RD
```

The code is organised by layer under `com.shopsphere`:

| Package | Contents |
|---|---|
| `config` | `@ConfigurationProperties`, OpenAPI, admin bootstrap |
| `security` | JWT service and filter, denylist, rate limiting, JSON 401/403 |
| `controller` | thin REST controllers |
| `service`, `inventory`, `payment` | business logic and transaction boundaries |
| `entity`, `repository` | JPA model and queries |
| `dto`, `mapper` | API contract, decoupled from the entities |
| `cache` | cache names, keys, TTLs, after-commit eviction, error handler |
| `exception` | typed exceptions and the global handler |

## Features

- **Auth:** registration with strong-password validation, BCrypt hashing, login, JWT access tokens and refresh tokens.
  - Refresh tokens rotate on every use and are stored only as SHA-256 hashes; reusing a rotated token revokes the whole token family.
  - Logout puts the access token on a denylist.
  - Changing the password, or an admin deactivating the account, revokes all sessions.
  - Login, register, refresh and change-password are rate-limited.
- **Catalogue:** category and product CRUD (admin), soft delete, paging, a whitelist of sort fields, filters (category, price range), `pg_trgm`-indexed name search, popular products, ETag/304 on detail reads.
- **Cart:** add, update, remove and clear, with stock validation and a price estimate (tax and shipping).
- **Orders:** atomic checkout that locks the products and snapshots prices. The status machine is `PENDING → CONFIRMED → PROCESSING → SHIPPED → DELIVERED`, with cancellation allowed until shipping. Customers can cancel, which restores stock and refunds the payment.
- **Inventory:** stock is never oversold. `SELECT … FOR UPDATE` locks products in a deterministic order, and a `CHECK (stock >= 0)` constraint backs it up. Every stock movement writes an audit row, and admins can adjust stock.
- **Payments (simulated):**
  - success or failure is chosen by the client;
  - retries are allowed after a failure;
  - double charging is blocked by a partial unique index;
  - an `Idempotency-Key` replays the original response;
  - a payment completed for an order cancelled mid-flight is refunded.
- **Reviews:** only verified purchasers of delivered orders can review, once per product. The product's average rating and review count are kept up to date.
- **Caching:** cache-aside for product detail, listings, search, category pages, popular products and categories.
  - Each cache has its own TTL and is evicted after the write transaction commits.
  - `CACHE_ENABLED=false` switches caching off for A/B benchmarking.
  - If Redis is down, cache errors are logged and requests go straight to PostgreSQL, failing fast instead of hanging.
- **Consistent API:** one response envelope, typed error codes, field-level validation errors, no stack traces in responses.

## Quick start

Prerequisites: JDK 25, PostgreSQL, Redis. Full per-OS instructions are in [docs/INSTALLATION.md](docs/INSTALLATION.md).

```bash
cp .env.example .env            # then set DB credentials, a fresh JWT_SECRET, ADMIN_EMAIL/ADMIN_PASSWORD
./mvnw spring-boot:run          # Windows: .\mvnw.cmd spring-boot:run
```

- API docs: http://localhost:8080/swagger-ui.html
- Health: http://localhost:8080/actuator/health

The default `dev` profile also seeds 8 categories and 10,015 products.

### Example

```bash
# register (returns accessToken + refreshToken)
curl -s -X POST localhost:8080/api/auth/register -H "Content-Type: application/json" \
  -d '{"email":"jane@example.com","password":"Str0ng!Passw0rd","firstName":"Jane","lastName":"Doe"}'

TOKEN=...   # data.accessToken from the response

curl -s "localhost:8080/api/products/search?q=coffee&size=5"
curl -s -X POST localhost:8080/api/cart/items -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" -d '{"productId":15,"quantity":2}'
curl -s -X POST localhost:8080/api/orders -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" -d '{"shippingAddress":"221B Baker Street, London NW1 6XE"}'
curl -s -X POST localhost:8080/api/payments -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" -H "Idempotency-Key: order-1-attempt-1" \
  -d '{"orderId":1,"method":"UPI","simulateOutcome":"SUCCESS"}'
```

## API overview

| Area | Endpoints |
|---|---|
| Auth | `POST /api/auth/register`, `/login`, `/refresh`, `/logout` |
| Users | `GET/PUT /api/users/profile`, `PUT /api/users/change-password`, admin: `GET /api/admin/users`, `PUT /api/admin/users/{id}/status` |
| Categories | `GET /api/categories`, `GET /api/categories/{id}`, admin: `POST`, `PUT`, `DELETE` |
| Products | `GET /api/products`, `/search`, `/category/{id}`, `/popular`, `/{id}`, admin: `POST`, `PUT /{id}`, `DELETE /{id}` |
| Reviews | `GET/POST /api/products/{id}/reviews`, `PUT/DELETE /api/reviews/{id}` |
| Cart | `GET /api/cart`, `POST /api/cart/items`, `PUT/DELETE /api/cart/items/{id}`, `DELETE /api/cart/clear` |
| Orders | `POST /api/orders`, `GET /api/orders`, `/history`, `/{id}`, `PUT /api/orders/{id}/cancel`, admin: `PUT /api/admin/orders/{id}/status` |
| Payments | `POST /api/payments`, `GET /api/payments/{id}`, `GET /api/payments/order/{orderId}` |
| Inventory | admin: `POST /api/admin/inventory/products/{id}/adjustments`, `GET …/transactions` |

Request and response shapes, access rules and every error code are in [docs/API.md](docs/API.md).

## Database

There are 13 tables: users, roles and refresh tokens; the catalogue, carts, orders, payments, reviews and the inventory ledger. Integrity rules are enforced in the schema as well as in code: check constraints, unique keys and a partial unique index for payments.

- ER diagram: [docs/ER-DIAGRAM.md](docs/ER-DIAGRAM.md)
- Indexes, with real `EXPLAIN ANALYZE` plans: [docs/QUERY-OPTIMIZATION.md](docs/QUERY-OPTIMIZATION.md)

## Testing

```bash
./mvnw test
```

86 tests, all passing at the time of writing:

- **55 unit tests:** pricing, the order state machine and domain rules, JWT, inventory, orders, payments (including gateway failure and cancellation races), cart, auth, cache keys and rate limiting.
- **31 integration tests** that boot the whole application on a random port against a real embedded PostgreSQL 14 and an embedded Redis:

| Test class | What it checks |
|---|---|
| `AuthIT` | register, login, refresh rotation and reuse detection, logout denylist, roles |
| `CatalogIT` | CRUD, search, caching and eviction, ETag 304 |
| `OrderFlowIT` | cart → order → payment → fulfilment → review, cancellation and refund |
| `ConcurrentCheckoutIT` | 25 parallel buyers for 5 units give exactly 5 orders and stock 0; 10 parallel payments give exactly 1 success |
| `RedisOutageIT` | Redis is stopped mid-test; the API keeps serving from PostgreSQL |
| `InfrastructureIT` | migrations, health, Swagger |
| `SeedDataIT` | the dev seed applies cleanly |

## Postman

Import [`postman/ShopSphere.postman_collection.json`](postman/ShopSphere.postman_collection.json) with the `ShopSphere Local` environment and set `adminEmail` and `adminPassword`. Then run the collection top to bottom.

It has 96 requests. Each one asserts its status and error code, covering:

- unauthorized access, wrong roles and tampered tokens;
- validation errors and duplicates;
- insufficient stock in the cart and at checkout;
- failed and duplicate payments, and idempotent replay;
- invalid status transitions;
- deactivated accounts and logout.

## Performance

[docs/PERFORMANCE.md](docs/PERFORMANCE.md) describes the methodology, how to reproduce the runs (JMeter plan [`perf/jmeter/shopsphere-load-test.jmx`](perf/jmeter/shopsphere-load-test.jmx) or the JDK load generator in [`perf/loadgen`](perf/loadgen)), and the measured cache-on vs cache-off results with their caveats. Only measured numbers are reported there.

## Project layout

```
src/main/java/com/shopsphere/   application code (see Architecture)
src/main/resources/
  application*.yml              common, dev, perf configuration
  db/migration/                 Flyway schema (V1)
  db/seed/                      dev-only sample data (V100)
src/test/java/com/shopsphere/   unit/, integration/, support/
docs/                           installation, API, ER diagram, query optimization, performance, sql/
postman/                        collection + local environment
perf/                           JMeter plan, JDK load generator, run script
```

## Security notes

- No credentials or keys live in the code or config. Everything comes from environment variables or a git-ignored `.env`; see [.env.example](.env.example).
- The app refuses to start with a missing or weak JWT secret.
- Passwords are hashed with BCrypt. Refresh tokens are stored only as hashes.
- Responses never include password hashes, tokens of other users or stack traces.
- Users can only reach their own carts, orders, payments and reviews: other users' resources return 404 rather than 403, so their existence isn't revealed.
- The payment simulation accepts no card data.

## Screenshots

Swagger UI screenshots are not included in the repository yet. To see the API docs, start the app and open `/swagger-ui.html`.
