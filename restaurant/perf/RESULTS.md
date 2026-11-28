# Performance results

What each PR of the [performance design](../.docs/designs/2026-11-28-performance-tasks-design.md) measured or changed, for the mentor to read in order.

## Actuator (#135)

`/actuator/health` is public on every profile. It answers with the overall status only, and that status includes the database check. On the local, dev and docker profiles Actuator also exposes `metrics`, `loggers` and `httpexchanges`. They need a valid token but no permission, since they exist only on local runs. `httpexchanges` keeps the last 100 requests in memory. `env`, `heapdump` and `configprops` are never exposed: they answer 404 even to a logged-in caller.

## Load test (#133)

**Setup.** One machine (Ryzen 5 3600, 6 cores / 12 threads, 15 GB) runs everything: Postgres 16 and Keycloak 26.5.7 in compose, the application from its jar on JDK 17 with SQL logging off, and JMeter 5.6.3 in Docker on the host network. The database is `restaurant_perf` with the [seed](seed/seed.sql): 100 restaurants, 10,000 customers, 1,000,000 orders. This run's cart plan also ordered from the two open restaurants Flyway seeds; `export-items.sh` now leaves them out, because their low stock would run out over repeated runs. Each plan runs 500 threads × 2 loops, all started within one second. How to reproduce: [perf/README.md](README.md).

### Login (`login.jmx`)

| Label | Samples | Errors | Mean | p90 | p99 | Throughput |
|---|---|---|---|---|---|---|
| login | 1000 | 0% | 2964 ms | 4615 ms | 4745 ms | 122.8 req/s |

Keycloak answered every request, but 500 simultaneous logins queue: the mean is ~3 s. That is most likely password hashing (Keycloak hashes with PBKDF2 by default), which is CPU-bound and here shares six cores with everything else. The same plan with a 10 s ramp-up, where the logins hardly overlap, ran at 58 ms mean.

**Caveat:** this is Keycloak's password grant on a dedicated load-test client, not the email-code login real users go through, which has no password and can't be scripted without reading codes from Mailpit.

JMeter's report of this run: [`perf/reports/login.pdf`](reports/login.pdf).

### Add to cart and place order (`cart-order.jmx`)

A setUp group first signs the 500 users up and gives each an address (not measured). Then each thread logs in once and runs two loops of add to cart → place order (cash on delivery) → order history.

| Label | Samples | Errors | Mean | p90 | p99 | Throughput |
|---|---|---|---|---|---|---|
| login (once per thread) | 500 | 0% | 2360 ms | 3993 ms | 4409 ms | 82.6 req/s |
| add to cart | 1000 | 0% | 711 ms | 1300 ms | 1878 ms | 137.5 req/s |
| place order | 1000 | 0% | 668 ms | 1302 ms | 1844 ms | 140.6 req/s |
| order history | 1000 | 0% | 544 ms | 1149 ms | 1832 ms | 148.6 req/s |

No request failed. That says nothing yet about lost stock updates: stock is 1,000,000 per item and nothing compares it after the run.

**Actuator during the run** (`http.server.requests`, time spent inside the application):

| Endpoint | Count | Mean | Max |
|---|---|---|---|
| `POST /api/v1/cart/items` | 1000 | 472 ms | 2535 ms |
| `POST /api/v1/orders` | 1000 | 449 ms | 2218 ms |
| `GET /api/v1/orders` | 1000 | 355 ms | 1831 ms |

`hikaricp.connections.active` peaked at **10**, which is the default pool size, and `hikaricp.connections.pending` at **189**. So the pool is the bottleneck: at peak, nearly 200 requests were waiting for a connection rather than working. In a 5-thread trial run the same endpoints averaged 17–26 ms (add to cart 17 ms, place order 26 ms, order history 17 ms). Order history reads one customer's few orders through the existing `(customer_id, order_created_at)` index, so its 355 ms is waiting for a connection, not the million-row table. Sizing the pool is left to the optional query-performance PR (see the design's PR 5).

## Indexes and query config (#134)

**Setup:** same machine and database as the load test (`restaurant_perf`, about 1.0M orders), application stopped, `perf/explain/explain.sql` run with the second of two runs of each query kept. "Warm" means only that: the table is larger than `shared_buffers`, so the before plans still show pages read from the OS cache (`read=`). The script picked the inputs: restaurant 5 (10,015 orders, the most) and customer 6114 (100 orders, the most). The stale section runs on 1,000 temporary `PLACED` rows (the auto-reject job empties the real ones), rolled back afterwards, so before and after saw identical data. After: V19 applied, `ANALYZE orders` run.

| Query | Before: scan | Before: time | Before: buffers | After: scan | After: time | After: buffers |
|---|---|---|---|---|---|---|
| Stale `PLACED` orders (auto-reject job) | Parallel Seq Scan | 42.6 ms | hit 12,398, read 11,419 | Index Scan `idx_orders_placed_created` | 0.30 ms | hit 921 |
| Restaurant active-order check | Parallel Seq Scan | 36.0 ms | hit 12,596, read 11,227 | Bitmap Index Scan `idx_orders_restaurant_created` | 3.0 ms | hit 694 |
| Customer order history, first page | Index Scan `idx_orders_customer_created` | 0.063 ms | hit 36 | unchanged | 0.078 ms | hit 36 |

The history query already used its index, so nothing changed (the difference is noise).

The active-order check still reads all 10,015 of the restaurant's rows through the index, because it has no active orders (so `LIMIT 1` never stops early) and the status is filtered on the heap. It is about 12x faster, not constant-time; an index on `(restaurant_id, order_status)` would fix that if it ever matters.

The plan excerpts below are trimmed to the nodes that matter; the full output is in `perf/explain/out/`.

<details><summary>Stale orders, before and after</summary>

```text
Gather  (actual time=0.362..42.522 rows=1000 loops=1)
  Buffers: shared hit=12398 read=11419
  ->  Parallel Seq Scan on orders o1_0  (actual time=8.258..35.340 rows=333 loops=3)
        Filter: (order_status = 'PLACED' AND order_created_at < (now() - '00:15:00'::interval))
        Rows Removed by Filter: 333337
Execution Time: 42.565 ms
```

```text
Index Scan using idx_orders_placed_created on orders o1_0  (actual time=0.006..0.265 rows=1000 loops=1)
  Index Cond: (order_created_at < (now() - '00:15:00'::interval))
  Buffers: shared hit=921
Execution Time: 0.299 ms
```
</details>

<details><summary>Restaurant active-order check, before and after</summary>

```text
Limit  (actual time=30.797..36.003 rows=0 loops=1)
  ->  Gather  (actual rows=0 loops=1)
        Buffers: shared hit=12596 read=11227
        ->  Parallel Seq Scan on orders o1_0  (actual time=28.893..28.893 rows=0 loops=3)
              Filter: (restaurant_id = 5 AND order_status = ANY ('{PLACED,ACCEPTED,PREPARING,READY_FOR_PICKUP,PICKED_UP}'))
              Rows Removed by Filter: 333670
Execution Time: 36.013 ms
```

```text
Bitmap Heap Scan on orders o1_0  (actual time=3.033..3.033 rows=0 loops=1)
  Filter: ((order_status)::text = ANY ('{PLACED,ACCEPTED,PREPARING,READY_FOR_PICKUP,PICKED_UP}'::text[]))
  Rows Removed by Filter: 10015
  Buffers: shared hit=694
  ->  Bitmap Index Scan on idx_orders_restaurant_created  (actual time=0.367..0.367 rows=10060 loops=1)
        Index Cond: (restaurant_id = 5)
Execution Time: 3.043 ms
```
</details>

**Query config:** SQL logging (`show-sql`, `format_sql`) is now on only for the local, dev and docker profiles. Queries slower than 100 ms are logged on every profile, category `org.hibernate.SQL_SLOW`.

**Write cost:** every order insert and status change now maintains two more indexes (the partial one only when a row enters or leaves `PLACED`). Not measured here.

## Query counts (#134)

| Read | Rows (small → large) | Statements before | Statements after |
| --- | --- | --- | --- |
| Order details | 1 → 3 lines | 5 → 5 | 5 → 5 |
| Order history | 1 → 5 orders | 4 → 4 | 4 → 4 |
| List restaurants | 1 → 5 restaurants | 2 → 2 | 2 → 2 |
| View cart | 1 → 3 lines | 5 → 7 | 3 → 3 |

Counted: JDBC statements Hibernate prepared during one request, including the caller lookup on authenticated reads (list restaurants is public, so it has none). The tests assert the count is the same for the small and the large case, and pin it.

View cart grew by one select per line (the menu item behind each line); an entity graph on `CartRepository.findByIdAndCustomer_Id` loads lines and menu items in one query. Checkout reads the cart through the same method, so it gets the graph too.

**Remaining:** cart writes (`clearCart`, `removeCartItems`) read the cart through other methods and were not changed. The eager `Order.transaction` costs one extra select per order read, constant per request.

## Restaurant dashboard (#137)

`perf/jmeter/dashboard.jmx` on `restaurant_perf`, owner 1's restaurant (~9,100 orders this year), the application restarted per mode. Each period ran alone: 10 threads × 50 loops (under load, after a 20-loop warm-up), and one thread × 200 loops (latency, after a 10-thread warm-up; two runs agreed within 0.4 ms, the second is shown). Times in ms, mean / p95, from `results.jtl`. 0 errors in every run.

| Period | Orders in period | 1 thread: sequential | 1 thread: parallel | 10 threads: sequential | 10 threads: parallel |
| --- | --- | --- | --- | --- | --- |
| day | 26 | 4.8 / 18 | 2.8 / 4 | 9.4 / 14 | 7.4 / 11 |
| week | 175 | 5.0 / 17 | 2.9 / 4 | 6.6 / 10 | 5.7 / 8 |
| month | 751 | 19.9 / 22 | 18.5 / 20 | 38.4 / 58 | 54.8 / 79 |
| year | 9,110 | 25.7 / 28 | 20.6 / 22 | 52.2 / 79 | 73.7 / 96 |

Measured on 2026-11-28, so the week (from Monday) is shorter than the month.

These runs used a temporary `app.dashboard.parallel` property for the sequential columns and a dedicated 3-thread executor for the parallel ones. Both were removed afterwards as more than the dashboard needs: it now always runs its queries in parallel on the common pool, so the ten-caller connection cap described below no longer applies.

JMeter's report of the one-thread parallel run: [`perf/reports/dashboard.pdf`](reports/dashboard.pdf). The other runs' reports were not kept.

**One caller:** parallel wins, by about 2 ms for day and week and 1.5–5 ms for month and year. Sequential pays the three queries' round trips back to back, parallel pays the slowest one; for month and year one aggregate dominates, so overlapping the other two saves little. Sequential's day and week p95 (17–18 ms against a 5 ms mean) is a tail we did not chase. A first single-caller run, made before any multi-thread warm-up, measured sequential day and week at about 14 ms, slower than under load, so these figures need a warm application.

**Ten callers:** parallel loses on month and year. The dashboard pool has three threads, so ten requests' thirty queries queue behind three workers: the pool peaked at 4 active Hikari connections in parallel mode against 9 in sequential, where every request thread runs its own queries. That is the bounded pool doing its job, capping the dashboard's share of the 10-connection Hikari pool so the dashboard cannot starve orders and carts, and it costs latency under load. A bigger pool would trade that protection back for speed.
