-- =====================================================================
-- ShopSphere - query plan analysis for the hottest queries.
-- Run against a database migrated with the dev profile (10,015 seeded products):
--   psql -U shopsphere -d shopsphere -f docs/sql/explain-analyze.sql
-- Each statement mirrors the SQL Hibernate generates for the corresponding API call
-- (enable SQL_LOG_LEVEL=DEBUG to see the exact statements).
-- =====================================================================

\echo '=== 1. Product search: GET /api/products/search?q=item 42 (pg_trgm GIN index) ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT p.*, c.*
FROM products p JOIN categories c ON c.id = p.category_id
WHERE p.status = 'ACTIVE' AND lower(p.name) LIKE '%item 42%' ESCAPE '\'
ORDER BY p.sold_count DESC, p.id
LIMIT 20;

\echo '=== 1b. Selective search term: GET /api/products/search?q=item 9876 ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT p.*, c.*
FROM products p JOIN categories c ON c.id = p.category_id
WHERE p.status = 'ACTIVE' AND lower(p.name) LIKE '%item 9876%' ESCAPE '\'
ORDER BY p.sold_count DESC, p.id
LIMIT 20;

\echo '=== 2. Category listing: GET /api/products/category/3 (idx_products_category_status) ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT p.*, c.*
FROM products p JOIN categories c ON c.id = p.category_id
WHERE p.status = 'ACTIVE' AND p.category_id = 3
ORDER BY p.created_at DESC, p.id
LIMIT 20;

\echo '=== 3. Price range: GET /api/products?minPrice=100&maxPrice=200&sortBy=PRICE (idx_products_status_price) ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT p.*, c.*
FROM products p JOIN categories c ON c.id = p.category_id
WHERE p.status = 'ACTIVE' AND p.price BETWEEN 100 AND 200
ORDER BY p.price, p.id
LIMIT 20;

\echo '=== 4. Popular products: GET /api/products/popular (idx_products_status_sold) ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT p.*, c.*
FROM products p JOIN categories c ON c.id = p.category_id
WHERE p.status = 'ACTIVE'
ORDER BY p.sold_count DESC, p.id
LIMIT 10;

\echo '=== 5. Login lookup: POST /api/auth/login (uk_users_email) ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT * FROM users WHERE email = 'admin@shopsphere.local';

\echo '=== 6. Order history: GET /api/orders/history (idx_orders_user_created) ==='
EXPLAIN (ANALYZE, BUFFERS)
SELECT o.id, o.order_number, o.status, o.total_amount,
       (SELECT count(*) FROM order_items oi WHERE oi.order_id = o.id), o.created_at
FROM orders o
WHERE o.user_id = 1
ORDER BY o.created_at DESC, o.id DESC
LIMIT 20;

\echo '=== 7. Checkout row lock: SELECT ... FOR UPDATE (primary key) ==='
BEGIN;
EXPLAIN (ANALYZE)
SELECT * FROM products WHERE id IN (1, 2, 3) ORDER BY id FOR UPDATE;
ROLLBACK;
