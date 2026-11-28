-- Run in one transaction (psql -1) so a failure leaves restaurant_perf empty.
-- Stop at the guard even when psql runs without -v ON_ERROR_STOP=1.
\set ON_ERROR_STOP on

DO $$
BEGIN
    IF current_database() <> 'restaurant_perf' THEN
        RAISE EXCEPTION 'seed.sql only runs against restaurant_perf, not %', current_database();
    END IF;
    IF EXISTS (SELECT 1 FROM users WHERE user_email = 'perf-owner-1@example.com') THEN
        RAISE EXCEPTION 'restaurant_perf is already seeded: drop and recreate it to reseed (perf/README.md)';
    END IF;
END $$;

INSERT INTO users (user_name, user_email)
SELECT 'Perf Restaurant ' || n, 'perf-owner-' || n || '@example.com'
FROM generate_series(1, 100) AS n;

INSERT INTO restaurants (user_id, restaurant_name, restaurant_description, restaurant_is_open)
SELECT user_id, user_name, 'Seeded for performance runs.', TRUE
FROM users
WHERE user_email LIKE 'perf-owner-%';

INSERT INTO menus (restaurant_id, menu_code, menu_category)
SELECT restaurant_id, 'PERF-R' || restaurant_id, 'Main'
FROM restaurants
WHERE restaurant_name LIKE 'Perf Restaurant %';

INSERT INTO menu_items (menu_id, menu_item_code, menu_item_name, menu_item_price, menu_item_stock)
SELECT menu_id, menu_code || '-I' || k, 'Item ' || k, round((20 + random() * 280)::numeric, 2), 1000000
FROM menus, generate_series(1, 20) AS k
WHERE menu_code LIKE 'PERF-R%';

INSERT INTO users (user_name, user_email)
SELECT 'Perf Customer ' || n, 'perf-customer-' || n || '@example.com'
FROM generate_series(1, 10000) AS n;

INSERT INTO customers (user_id)
SELECT user_id FROM users WHERE user_email LIKE 'perf-customer-%';

INSERT INTO addresses (customer_id, address_label, address_line, address_city, address_area, address_is_default)
SELECT c.customer_id, 'Home', c.customer_id || ' Perf Street', 'Cairo', 'Downtown', TRUE
FROM customers c
JOIN users u ON u.user_id = c.user_id
WHERE u.user_email LIKE 'perf-customer-%';

CREATE TEMP TABLE perf_customers ON COMMIT DROP AS
SELECT row_number() OVER (ORDER BY c.customer_id) - 1 AS idx, c.customer_id, a.address_id
FROM customers c
JOIN users u ON u.user_id = c.user_id
JOIN addresses a ON a.customer_id = c.customer_id
WHERE u.user_email LIKE 'perf-customer-%';

CREATE TEMP TABLE perf_restaurants ON COMMIT DROP AS
SELECT row_number() OVER (ORDER BY restaurant_id) - 1 AS idx, restaurant_id
FROM restaurants
WHERE restaurant_name LIKE 'Perf Restaurant %';

CREATE TEMP TABLE perf_items ON COMMIT DROP AS
SELECT m.restaurant_id, row_number() OVER (PARTITION BY m.restaurant_id ORDER BY mi.menu_item_id) - 1 AS idx,
       mi.menu_item_id, mi.menu_item_name, mi.menu_item_price
FROM menu_items mi
JOIN menus m ON m.menu_id = mi.menu_id
WHERE m.menu_code LIKE 'PERF-R%';
CREATE INDEX ON perf_items (restaurant_id, idx);

INSERT INTO orders (customer_id, restaurant_id, address_id, order_status, order_total, order_created_at,
                    order_rejection_reason)
SELECT c.customer_id, r.restaurant_id, c.address_id,
       CASE WHEN g % 100 < 85 THEN 'DELIVERED' WHEN g % 100 < 90 THEN 'REJECTED' ELSE 'CANCELLED' END,
       0,
       now() - random() * interval '365 days',
       CASE WHEN g % 100 BETWEEN 85 AND 89 THEN 'TOO_BUSY' END
FROM generate_series(1, 1000000) AS g
JOIN perf_customers c ON c.idx = g % 10000
JOIN perf_restaurants r ON r.idx = (g / 7) % 100;

-- A few recent PLACED orders; AutoRejectStaleOrdersJob rejects them once the app runs past the cutoff.
UPDATE orders
SET order_status = 'PLACED', order_rejection_reason = NULL,
    order_created_at = now() - random() * interval '15 minutes'
WHERE order_id IN (
    SELECT order_id FROM orders o JOIN perf_restaurants r ON r.restaurant_id = o.restaurant_id
    ORDER BY order_id DESC LIMIT 500
);

INSERT INTO order_items (order_id, menu_item_id, order_item_name, order_item_quantity, order_item_price)
SELECT o.order_id, i.menu_item_id, i.menu_item_name, 1 + (o.order_id + k) % 3, i.menu_item_price
FROM orders o
JOIN perf_restaurants r ON r.restaurant_id = o.restaurant_id
CROSS JOIN generate_series(0, 2) AS k
JOIN perf_items i ON i.restaurant_id = o.restaurant_id AND i.idx = (o.order_id + k) % 20;

UPDATE orders o
SET order_total = t.total
FROM (
    SELECT order_id, sum(order_item_price * order_item_quantity) AS total
    FROM order_items
    GROUP BY order_id
) t
WHERE t.order_id = o.order_id;

INSERT INTO order_status_history (order_id, order_status_history_from, order_status_history_to,
                                  order_status_history_actor_role, order_status_history_at)
SELECT order_id, 'PLACED', 'ACCEPTED', 'RESTAURANT', order_created_at + interval '5 minutes'
FROM orders WHERE order_status = 'DELIVERED'
UNION ALL
SELECT order_id, 'ACCEPTED', 'DELIVERED', 'COURIER', order_created_at + interval '45 minutes'
FROM orders WHERE order_status = 'DELIVERED'
UNION ALL
SELECT order_id, 'PLACED', 'REJECTED', 'RESTAURANT', order_created_at + interval '5 minutes'
FROM orders WHERE order_status = 'REJECTED'
UNION ALL
SELECT order_id, 'PLACED', 'CANCELLED', 'CUSTOMER', order_created_at + interval '2 minutes'
FROM orders WHERE order_status = 'CANCELLED';

INSERT INTO order_ratings (order_id, order_rating_score, order_rating_created_at)
SELECT order_id, 1 + order_id % 5, order_created_at + interval '1 hour'
FROM orders
WHERE order_status = 'DELIVERED' AND order_id % 10 < 3;

ANALYZE;
