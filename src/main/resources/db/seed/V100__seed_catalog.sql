-- =====================================================================
-- Sample catalogue data (loaded only when classpath:db/seed is on flyway.locations,
-- i.e. the dev profile). No users or passwords are seeded here: the administrator
-- account is created at startup from ADMIN_EMAIL / ADMIN_PASSWORD environment variables.
-- =====================================================================

INSERT INTO categories (name, description) VALUES
    ('Electronics',      'Phones, laptops, audio and accessories'),
    ('Books',            'Fiction, non-fiction and technical books'),
    ('Home & Kitchen',   'Cookware, appliances and home essentials'),
    ('Fashion',          'Clothing, footwear and accessories'),
    ('Sports & Outdoors','Fitness equipment and outdoor gear'),
    ('Toys & Games',     'Toys, board games and puzzles'),
    ('Beauty',           'Skincare, haircare and grooming'),
    ('Grocery',          'Pantry staples and snacks');

-- Hand-written showcase products
INSERT INTO products (name, description, sku, price, category_id, stock_quantity, image_url, sold_count) VALUES
    ('Aurora X1 Smartphone',          '6.5" OLED, 128 GB storage, dual camera',             'ELEC-AUR-X1',   499.00, (SELECT id FROM categories WHERE name = 'Electronics'),   120, 'https://images.example.com/products/aurora-x1.jpg', 340),
    ('Nimbus 14 Ultrabook',           '14" laptop, 16 GB RAM, 512 GB SSD',                  'ELEC-NIM-14',   999.00, (SELECT id FROM categories WHERE name = 'Electronics'),    45, 'https://images.example.com/products/nimbus-14.jpg',  95),
    ('Pulse Wireless Earbuds',        'Active noise cancellation, 24h battery',             'ELEC-PLS-EB',    79.99, (SELECT id FROM categories WHERE name = 'Electronics'),   300, 'https://images.example.com/products/pulse-eb.jpg',  610),
    ('Designing Data Systems',        'A practical guide to data-intensive applications',  'BOOK-DDS-001',   42.50, (SELECT id FROM categories WHERE name = 'Books'),         200, 'https://images.example.com/products/dds.jpg',       220),
    ('The Clean Coder Handbook',      'Professional practices for software engineers',     'BOOK-TCC-002',   29.99, (SELECT id FROM categories WHERE name = 'Books'),         150, 'https://images.example.com/products/tcc.jpg',       180),
    ('Cast Iron Skillet 12"',         'Pre-seasoned, oven safe',                           'HOME-CIS-12',    34.95, (SELECT id FROM categories WHERE name = 'Home & Kitchen'),  80, 'https://images.example.com/products/skillet.jpg',   140),
    ('Pour-Over Coffee Kit',          'Glass dripper, kettle and filters',                 'HOME-POC-01',    54.00, (SELECT id FROM categories WHERE name = 'Home & Kitchen'),  60, 'https://images.example.com/products/pourover.jpg',   75),
    ('Trail Runner Shoes',            'Lightweight trail running shoes',                   'FASH-TRS-42',    89.00, (SELECT id FROM categories WHERE name = 'Fashion'),        110, 'https://images.example.com/products/trail.jpg',     260),
    ('Merino Wool Hoodie',            'Temperature-regulating merino hoodie',              'FASH-MWH-M',     65.00, (SELECT id FROM categories WHERE name = 'Fashion'),         90, 'https://images.example.com/products/hoodie.jpg',     130),
    ('Adjustable Dumbbell Set',       '2-24 kg adjustable dumbbells (pair)',               'SPRT-ADS-24',   249.00, (SELECT id FROM categories WHERE name = 'Sports & Outdoors'), 25, 'https://images.example.com/products/dumbbell.jpg',   55),
    ('Ultralight Camping Tent',       '2-person, 1.2 kg, 3-season tent',                   'SPRT-UCT-2P',   189.00, (SELECT id FROM categories WHERE name = 'Sports & Outdoors'), 30, 'https://images.example.com/products/tent.jpg',       40),
    ('Strategy Board Game Classic',   'Award-winning strategy game for 2-4 players',       'TOYS-SBG-01',    39.99, (SELECT id FROM categories WHERE name = 'Toys & Games'),   140, 'https://images.example.com/products/boardgame.jpg', 300),
    ('1000-Piece Landscape Puzzle',   'Premium jigsaw puzzle',                             'TOYS-PZL-1000',  19.99, (SELECT id FROM categories WHERE name = 'Toys & Games'),   200, 'https://images.example.com/products/puzzle.jpg',     90),
    ('Vitamin C Serum',               'Brightening facial serum, 30 ml',                   'BEAU-VCS-30',    24.00, (SELECT id FROM categories WHERE name = 'Beauty'),         250, 'https://images.example.com/products/serum.jpg',     410),
    ('Organic Arabica Coffee Beans',  '1 kg medium roast whole beans',                     'GROC-OAC-1KG',   18.50, (SELECT id FROM categories WHERE name = 'Grocery'),        500, 'https://images.example.com/products/coffee.jpg',    720);

-- Bulk-generated catalogue (10,000 products) so that indexes, pagination and caching
-- are exercised against a realistically sized table during load testing.
WITH cats AS (
    SELECT id, name, (row_number() OVER (ORDER BY id) - 1) AS idx FROM categories
)
INSERT INTO products (name, description, sku, price, category_id, stock_quantity, image_url, sold_count)
SELECT
    format('%s Item %s', c.name, gs),
    format('Generated sample product %s in category %s', gs, c.name),
    format('GEN-%s', lpad(gs::text, 6, '0')),
    round((5 + (gs * 37 % 995) + (gs % 100) / 100.0)::numeric, 2),
    c.id,
    10000 + (gs % 500),
    format('https://images.example.com/products/gen-%s.jpg', gs),
    (gs * 7919) % 1000
FROM generate_series(1, 10000) AS gs
JOIN cats c ON c.idx = gs % (SELECT count(*) FROM cats);

-- Opening-balance audit rows for every seeded product
INSERT INTO inventory_transactions (product_id, quantity_change, stock_after, type, reference, note)
SELECT id, stock_quantity, stock_quantity, 'INITIAL_STOCK', 'SEED', 'Initial seed data'
FROM products;

ANALYZE products;
