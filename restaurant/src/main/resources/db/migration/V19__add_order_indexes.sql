-- order_created_at second so a restaurant's orders can be listed newest first; the active-order check uses only restaurant_id.
CREATE INDEX idx_orders_restaurant_created ON orders (restaurant_id, order_created_at);

-- Read by the auto-reject job. Partial because only a handful of orders are ever PLACED, so the index stays tiny.
CREATE INDEX idx_orders_placed_created ON orders (order_created_at)
    WHERE order_status = 'PLACED';
