# API Reference

The live, always-current reference is the OpenAPI UI that the running app serves:

- Swagger UI: `http://localhost:8080/swagger-ui.html`, with groups *all*, *storefront* and *admin*
- OpenAPI JSON: `http://localhost:8080/v3/api-docs`

This page summarises the contract. To exercise every endpoint, including the error cases, import [`postman/ShopSphere.postman_collection.json`](../postman/ShopSphere.postman_collection.json).

## Conventions

**Authentication.** Send `Authorization: Bearer <accessToken>`. Access tokens are JWTs (HS256) that live 15 minutes by default (`JWT_ACCESS_TOKEN_TTL`). Refresh tokens are opaque random strings that live 7 days by default (`JWT_REFRESH_TOKEN_TTL`) and are single-use: every refresh returns a new pair, and presenting an already-used refresh token revokes all of that user's refresh tokens.

**Roles.** `CUSTOMER` is assigned at registration. `ADMIN` belongs to the bootstrap admin account (`ADMIN_EMAIL` / `ADMIN_PASSWORD`).

**Envelope.** Every response, success or error, uses the same shape:

```json
{ "success": true, "message": "Product retrieved successfully", "data": { ... }, "timestamp": "2026-12-15T10:00:00" }
```

For errors, `data` is an error object:

```json
{
  "success": false,
  "message": "Validation failed",
  "data": {
    "status": 400,
    "errorCode": "VALIDATION_FAILED",
    "path": "/api/auth/register",
    "fieldErrors": { "email": "must be a well-formed email address" }
  },
  "timestamp": "2026-12-15T10:00:00"
}
```

**Pagination.** Paged endpoints accept `page` (0-based) and `size` (1–100, default 20) and return `{ content, page, size, totalElements, totalPages, first, last }`.

**Conditional GET.** `GET /api/products/{id}`, `GET /api/categories` and `GET /api/categories/{id}` return an `ETag` computed from `data`. Sending it back in `If-None-Match` returns `304 Not Modified` with no body while the resource is unchanged.

**Rate limiting.** Login, register, refresh and change-password are limited to 10 requests per minute per client IP and path by default (`RATE_LIMIT_MAX_REQUESTS`, `RATE_LIMIT_WINDOW`). Exceeding the limit returns `429` with a `Retry-After` header. The `perf` profile turns the limit off.

## Endpoints

Access column: **public** = no token needed; **user** = any authenticated user; **owner** = the authenticated user's own data (admins may read any); **admin** = `ADMIN` role.

### Auth: `/api/auth`

| Method | Path | Access | Body | Success |
|---|---|---|---|---|
| POST | `/register` | public | `{email, password, firstName, lastName, phone?}` | 201, tokens + user |
| POST | `/login` | public | `{email, password}` | 200, tokens + user |
| POST | `/refresh` | public | `{refreshToken}` | 200, new token pair |
| POST | `/logout` | user | `{refreshToken?}`: omit it to revoke every session | 200 |

Passwords need 8–72 characters with upper case, lower case, a digit and a special character. Logout also places the current access token's `jti` on a Redis denylist until the token expires.

### Users: `/api/users` and `/api/admin/users`

| Method | Path | Access | Body |
|---|---|---|---|
| GET | `/api/users/profile` | user | |
| PUT | `/api/users/profile` | user | `{firstName, lastName, phone?}` |
| PUT | `/api/users/change-password` | user | `{currentPassword, newPassword}`. Revokes all refresh tokens. |
| GET | `/api/admin/users?page&size` | admin | |
| PUT | `/api/admin/users/{userId}/status` | admin | `{active: true\|false}`. Deactivating revokes the user's sessions. |

### Categories: `/api/categories`

| Method | Path | Access | Body |
|---|---|---|---|
| GET | `/` | public | all categories (cached, ETag) |
| GET | `/{id}` | public | (cached, ETag) |
| POST | `/` | admin | `{name, description?}`. Names are unique, case-insensitive. |
| PUT | `/{id}` | admin | `{name, description?}` |
| DELETE | `/{id}` | admin | `422 CATEGORY_IN_USE` while the category still has products |

### Products: `/api/products`

| Method | Path | Access | Notes |
|---|---|---|---|
| GET | `/` | public | Filters: `q`, `categoryId`, `minPrice`, `maxPrice`. Sort: `sortBy` = `NEWEST` (default) \| `PRICE` \| `POPULARITY` \| `NAME` \| `RATING`, `direction` = `asc` \| `desc`. |
| GET | `/search?q=` | public | Case-insensitive name search (`pg_trgm`). Same filters; default sort `POPULARITY`. |
| GET | `/category/{categoryId}` | public | paged, sortable |
| GET | `/popular?limit=10` | public | top sellers, `limit` 1–50 |
| GET | `/{id}` | public | ETag. Inactive products return 404 except to admins. |
| POST | `/` | admin | `{name, description?, sku, price, categoryId, stockQuantity, imageUrl?, status?}`. Initial stock is recorded as an `INITIAL_STOCK` inventory transaction. |
| PUT | `/{id}` | admin | `{name, description?, sku, price, categoryId, imageUrl?, status}`. Stock cannot be changed here; use the inventory endpoint. |
| DELETE | `/{id}` | admin | soft delete (status `INACTIVE`) |

Catalogue reads are cached in Redis. Every write evicts the affected entries after its transaction commits.

### Reviews

| Method | Path | Access | Body |
|---|---|---|---|
| GET | `/api/products/{productId}/reviews` | public | paged |
| POST | `/api/products/{productId}/reviews` | user | `{rating 1-5, title?, comment?}`. Only for customers with a `DELIVERED` order containing the product; one review per product. |
| PUT | `/api/reviews/{reviewId}` | review author | `{rating, title?, comment?}` |
| DELETE | `/api/reviews/{reviewId}` | review author or admin | |

`averageRating` and `reviewCount` on the product are recalculated on every review change.

### Cart: `/api/cart`

| Method | Path | Access | Body |
|---|---|---|---|
| GET | `/` | user | cart with subtotal and estimated tax, shipping and total |
| POST | `/items` | user | `{productId, quantity}`. Adding a product already in the cart increases its quantity. |
| PUT | `/items/{itemId}` | user | `{quantity}` |
| DELETE | `/items/{itemId}` | user | |
| DELETE | `/clear` | user | |

Stock is checked on every add and update (`409 INSUFFICIENT_STOCK`); the per-line limit is 100 (`422 QUANTITY_LIMIT_EXCEEDED`). Stock is **not** reserved while items sit in the cart: it is decremented only at checkout.

### Orders: `/api/orders` and `/api/admin/orders`

| Method | Path | Access | Body |
|---|---|---|---|
| POST | `/api/orders` | user | `{shippingAddress}`. Turns the cart into an order. Returns 201 with status `PENDING`. |
| GET | `/api/orders?status&page&size` | user | own orders; admins see all |
| GET | `/api/orders/history?page&size` | user | own orders, newest first |
| GET | `/api/orders/{orderId}` | owner | |
| PUT | `/api/orders/{orderId}/cancel` | owner | `{reason?}`. Only `PENDING` or `CONFIRMED` orders. Restores stock and refunds a successful payment. |
| PUT | `/api/admin/orders/{orderId}/status` | admin | `{status, reason?}` |

Checkout runs in one transaction:

1. lock the cart's products (`FOR UPDATE`, ascending id);
2. re-validate stock and status;
3. snapshot names and prices into `order_items`;
4. calculate the totals;
5. decrement stock and write `ORDER_PLACED` inventory transactions;
6. clear the cart.

Totals: tax 8% of the subtotal; shipping 9.99, or free when the subtotal is at least 100 (all configurable under `shopsphere.order`).

The order status state machine:

```
PENDING ──► CONFIRMED ──► PROCESSING ──► SHIPPED ──► DELIVERED
   │            │             │
   └────────────┴─────────────┴──────► CANCELLED
```

`CONFIRMED` requires a successful payment, and a successful payment moves `PENDING` to `CONFIRMED` automatically. Any transition not shown above returns `409 INVALID_STATE_TRANSITION`.

### Payments (simulated): `/api/payments`

| Method | Path | Access | Body / headers |
|---|---|---|---|
| POST | `/` | owner of the order | `{orderId, method, simulateOutcome?}` + optional `Idempotency-Key` header |
| GET | `/{paymentId}` | owner | |
| GET | `/order/{orderId}` | owner | all attempts for the order |

- `method` is one of `CARD`, `UPI`, `NET_BANKING`, `WALLET` or `CASH_ON_DELIVERY`. No card numbers or other instrument data are accepted or stored, and nothing is charged.
- `simulateOutcome` is `SUCCESS` (the default) or `FAILURE`.
- Response codes: `201` for a successful payment, `200` with `status: FAILED` for a declined one.
- A failed attempt can be retried. A second payment while one is in flight or has succeeded returns `409 DUPLICATE_PAYMENT`.
- Replaying the same `Idempotency-Key` returns the original payment.
- If the order is cancelled while the gateway call is in flight, the charge is refunded.

### Inventory (admin): `/api/admin/inventory/products/{productId}`

| Method | Path | Body |
|---|---|---|
| POST | `/adjustments` | `{quantityChange, reason}`: positive adds stock, negative removes it. Stock can never go below 0 (409). |
| GET | `/transactions?page&size` | audit trail, newest first |

### Operations

| Path | Access |
|---|---|
| `/actuator/health` | public: database and Redis status |
| `/actuator/info` | public |
| `/actuator/metrics` (including `cache.gets` hit/miss counters) | admin |

## Error codes

| HTTP | errorCode | When |
|---|---|---|
| 400 | `VALIDATION_FAILED` | bean-validation failure; `fieldErrors` lists the fields |
| 400 | `BAD_REQUEST` | malformed JSON, wrong parameter type, unknown enum (for example `sortBy`) |
| 401 | `UNAUTHORIZED` | missing, invalid, expired or revoked access token |
| 401 | `AUTHENTICATION_FAILED` | wrong credentials; invalid, expired or reused refresh token |
| 403 | `ACCESS_DENIED` | authenticated but lacking the role |
| 403 | `ACCOUNT_DISABLED` | login to a deactivated account |
| 404 | `RESOURCE_NOT_FOUND` | unknown id, or a resource owned by another user |
| 404 | `NOT_FOUND` | unknown endpoint |
| 405 | `METHOD_NOT_ALLOWED` | |
| 409 | `DUPLICATE_RESOURCE` | duplicate email, SKU, category name or review |
| 409 | `INSUFFICIENT_STOCK` | cart add or update, checkout, or a stock adjustment below 0 |
| 409 | `INVALID_STATE_TRANSITION` | illegal order status change; paying a non-`PENDING` order |
| 409 | `DUPLICATE_PAYMENT` | a payment is already in flight or has succeeded |
| 409 | `CONCURRENT_MODIFICATION` | optimistic-lock conflict; retry the request |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | body not `application/json` |
| 422 | `EMPTY_CART`, `QUANTITY_LIMIT_EXCEEDED`, `PRODUCT_UNAVAILABLE`, `REVIEW_NOT_ELIGIBLE`, `CATEGORY_IN_USE`, `BUSINESS_RULE_VIOLATION` | business-rule violations |
| 429 | `RATE_LIMIT_EXCEEDED` | too many auth attempts |
| 503 | `RESOURCE_BUSY` | lock timeout under heavy contention; retry |
| 500 | `INTERNAL_ERROR` | unexpected; details are logged server-side, never returned |
