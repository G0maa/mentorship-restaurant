-- Read by delete-restaurant's active-order check and the PR 6 dashboard.
CREATE INDEX idx_orders_restaurant_created ON orders (restaurant_id, order_created_at);

-- Read by the auto-reject job. Partial because only a handful of orders are ever PLACED, so the index stays tiny.
CREATE INDEX idx_orders_placed_created ON orders (order_created_at)
    WHERE order_status = 'PLACED';
