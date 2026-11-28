#!/usr/bin/env bash
# Writes perf/jmeter/out/items.csv for cart-order.jmx: two orderable items per seeded restaurant.
# Flyway's own restaurants are left out: their stock is in the tens and repeated runs would drain it.
# The seed's ids come from identity columns, so they are only known once it has run.
set -euo pipefail

DIR=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$DIR/out"
{
  echo "restaurant_id,item_a,item_b"
  docker exec restaurant-postgres psql -U postgres -d "${PERF_DB:-restaurant_perf}" -qtA -F, -c "
    SELECT restaurant_id, min(menu_item_id), max(menu_item_id)
    FROM (
      SELECT r.restaurant_id, mi.menu_item_id,
             row_number() OVER (PARTITION BY r.restaurant_id ORDER BY mi.menu_item_id) AS n
      FROM restaurants r
      JOIN menus m ON m.restaurant_id = r.restaurant_id AND m.menu_deleted_at IS NULL
      JOIN menu_items mi ON mi.menu_id = m.menu_id
      WHERE m.menu_code LIKE 'PERF-R%'
        AND r.restaurant_is_open AND mi.menu_item_is_available AND mi.menu_item_deleted_at IS NULL
    ) items
    WHERE n <= 2
    GROUP BY restaurant_id
    HAVING count(*) = 2
    ORDER BY restaurant_id"
} > "$DIR/out/items.csv"
echo "$(($(wc -l < "$DIR/out/items.csv") - 1)) restaurants in $DIR/out/items.csv"
