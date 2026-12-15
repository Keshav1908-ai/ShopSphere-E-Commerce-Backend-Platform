# Query Optimization

This document lists the indexes ShopSphere creates and checks each one with a real `EXPLAIN (ANALYZE, BUFFERS)` plan.

## How the plans were captured

| | |
|---|---|
| Database | PostgreSQL 14.15 (64-bit, Windows), the same binaries the integration tests use |
| Data | the `dev` seed: 8 categories and 10,015 products, `ANALYZE`d after loading |
| Script | [`docs/sql/explain-analyze.sql`](sql/explain-analyze.sql). Each query mirrors the SQL Hibernate generates for the endpoint named in its heading. |
| Cache | warm buffers: every plan below shows `shared hit` only |

Re-run it yourself after starting the app once with the `dev` profile:

```bash
psql -U shopsphere -d shopsphere -f docs/sql/explain-analyze.sql
```

Times below are single executions on a developer laptop. They show which plan was chosen and the order of magnitude; they are not benchmarks.

## Indexes

| Index | Definition | Serves |
|---|---|---|
| `idx_products_category_status` | `(category_id, status)` | `GET /api/products/category/{id}`, category filter |
| `idx_products_status_price` | `(status, price)` | price-range filter and price sort |
| `idx_products_status_sold` | `(status, sold_count DESC)` | popularity sort, `/popular`, default search order |
| `idx_products_name_trgm` | GIN `lower(name) gin_trgm_ops` (`pg_trgm`) | `LIKE '%term%'` search. A B-tree cannot serve a leading wildcard. |
| `uk_products_sku` | unique `(sku)` | SKU uniqueness and lookup |
| `uk_users_email` | unique `(email)` | login lookup |
| `uk_categories_name_ci` | unique `lower(name)` | case-insensitive category uniqueness |
| `idx_orders_user_created` | `(user_id, created_at DESC)` | order history (per-user, newest first) |
| `idx_orders_created`, `idx_orders_status` | | admin order listing and filters |
| `idx_order_items_order`, `idx_order_items_product` | | loading order lines; the "has purchased" check for reviews |
| `ux_payments_order_active` | partial unique `(order_id) WHERE status IN ('INITIATED','SUCCESS')` | prevents double charging (integrity, not speed) |
| `idx_product_reviews_product_created` | `(product_id, created_at DESC)` | review listing |
| `idx_inventory_tx_product_created` | `(product_id, created_at DESC)` | stock audit trail |

## Plans

### 1. Search with a common term: `GET /api/products/search?q=item 42`

```
Limit (actual time=1.281..1.284 rows=20)
  -> Incremental Sort  Sort Key: p.sold_count DESC, p.id  Presorted Key: p.sold_count
     -> Nested Loop
        -> Index Scan using idx_products_status_sold on products p
              Index Cond: status = 'ACTIVE'
              Filter: lower(name) ~~ '%item 42%'   Rows Removed by Filter: 1699
        -> Memoize -> Index Scan using categories_pkey
Execution Time: 1.307 ms
```

"item 42" matches about 4% of the catalogue, so the planner walks products in popularity order and stops after 20 matches. That is cheaper than collecting every match through the trigram index and then sorting.

### 1b. Search with a selective term: `GET /api/products/search?q=item 9876`

```
Limit (actual time=0.193..0.194 rows=1)
  -> Sort
     -> Nested Loop
        -> Bitmap Heap Scan on products p
           -> Bitmap Index Scan on idx_products_name_trgm
                 Index Cond: lower(name) ~~ '%item 9876%'
Execution Time: 0.220 ms
```

For a rare term the planner switches to the trigram GIN index, reading 28 buffers instead of scanning 10,015 rows. Plans 1 and 1b together show why both indexes exist.

### 2. Category listing: `GET /api/products/category/3`

```
Limit (actual time=0.609..0.611 rows=20)
  -> Sort  Sort Method: top-N heapsort  Memory: 35kB
     -> Nested Loop
        -> Bitmap Heap Scan on products p
           -> Bitmap Index Scan on idx_products_category_status
                 Index Cond: category_id = 3 AND status = 'ACTIVE'   (1252 rows)
Execution Time: 0.647 ms
```

### 3. Price range sorted by price: `GET /api/products?minPrice=100&maxPrice=200&sortBy=PRICE`

```
Limit (actual time=0.055..0.057 rows=20)
  -> Incremental Sort  Presorted Key: p.price
     -> Index Scan using idx_products_status_price
           Index Cond: status = 'ACTIVE' AND price >= 100 AND price <= 200
Execution Time: 0.083 ms
```

The index returns rows already in price order, so only 21 rows are read for a page of 20.

### 4. Popular products: `GET /api/products/popular`

```
Limit (actual time=0.047..0.049 rows=10)
  -> Incremental Sort  Presorted Key: p.sold_count
     -> Index Scan using idx_products_status_sold   (11 rows read)
Execution Time: 0.066 ms
```

### 7. Checkout row lock: `SELECT ... FOR UPDATE`

```
LockRows (actual time=0.020..0.024 rows=3)
  -> Index Scan using products_pkey on products
        Index Cond: id = ANY ('{1,2,3}')
Execution Time: 0.038 ms
```

Checkout locks only the rows in the cart, through the primary key, in ascending id order. Two checkouts that share products always lock them in the same order, so they cannot deadlock. Integration test `ConcurrentCheckoutIT` runs 25 concurrent buyers for 5 units: it gets exactly 5 orders, 20 `INSUFFICIENT_STOCK` responses and final stock 0.

### 5 and 6. Login and order history: no meaningful plan captured

When the plans were captured, the `users` and `orders` tables were empty: the seed creates no users or orders. PostgreSQL therefore chose sequential scans, which is correct for empty tables. These plans say nothing about `uk_users_email` or `idx_orders_user_created`, so no claim is made for them here. To check them, create a realistic number of users and orders (for example by running the JMeter order scenario), run `ANALYZE`, then re-run queries 5 and 6 of the script.

## Other query-level choices

- **No N+1 queries:** order detail loads its items with an entity graph. Collections use `default_batch_fetch_size: 50`, and `fail_on_pagination_over_collection_fetch` makes Hibernate fail instead of paginating a collection fetch in memory.
- **Stable pagination:** every sort gets an `id` tiebreaker, so rows do not repeat or disappear between pages.
- **Whitelisted sorting:** only `NEWEST`, `PRICE`, `POPULARITY`, `NAME` and `RATING` are accepted, and each maps to an indexed or cheap column. Clients cannot sort on arbitrary columns.
- **Escaped search input:** `%`, `_` and `\` are escaped before building `LIKE` patterns, so user input cannot turn into a wildcard scan.
- **Batched writes:** `hibernate.jdbc.batch_size: 50` with ordered inserts and updates.
- **Partial updates:** `@DynamicUpdate` on `Product` writes only the changed columns when stock is decremented.
- **Connection pool:** HikariCP, default 30 connections (40 in the `perf` profile), with leak detection at 30 s.
