# Performance results

What each PR of the [performance design](../.docs/designs/2026-11-28-performance-tasks-design.md) measured or changed. How to reproduce: [README](README.md).

**Setup, for every measurement:** one machine (Ryzen 5 3600, 6 cores, 15 GB) runs the application (JDK 17), Postgres 16, Keycloak 26.5.7 and JMeter 5.6.3, with no resource limits. The database is `restaurant_perf`: 100 restaurants, 10,000 customers, 1,000,000 orders. Because everything shares one CPU, absolute numbers are indicative; comparisons within a section are what count.

## JMeter at a glance

Times in ms, mean / p90, 0 errors in every run. Reports: [login](reports/login.pdf), [cart-order](reports/cart-order.pdf), [dashboard](reports/dashboard.pdf).

| Plan | Load | Result |
|---|---|---|
| `login.jmx` | 500 threads × 2 logins, started within 1 s | 2964 / 4615. Keycloak's password hashing queues on the shared CPU; with a 10 s ramp-up the mean is 58 |
| `cart-order.jmx` | 500 threads × 2 loops of add to cart → place order → order history | 711 / 1300, 668 / 1302, 544 / 1149. All 10 DB connections busy, up to 189 requests waiting; with 5 threads the same calls take 17–26 |
| `cart-order.jmx`, pool 10 / 13 / 20 / 10 | as above | No size beat the noise between the two 10-connection runs (see [pool size](#connection-pool-size)) |
| `dashboard.jmx` | 1 thread × 200 and 10 threads × 50 per period | 3–26 ms for one caller; 6–74 ms for ten (see [dashboard](#restaurant-dashboard-137)) |

## Actuator (#135)

`/actuator/health` is public and returns the status only (database included). `metrics`, `loggers` and `httpexchanges` (last 100 requests) exist on the local, dev and docker profiles only, behind a token. `env`, `heapdump` and `configprops` are never exposed (404).

## Load test (#133)

| Label | Samples | Mean | p90 | p99 | Throughput |
|---|---|---|---|---|---|
| login (`login.jmx`) | 1000 | 2964 | 4615 | 4745 | 122.8/s |
| login (`cart-order.jmx`, once per thread) | 500 | 2360 | 3993 | 4409 | 82.6/s |
| add to cart | 1000 | 711 | 1300 | 1878 | 137.5/s |
| place order | 1000 | 668 | 1302 | 1844 | 140.6/s |
| order history | 1000 | 544 | 1149 | 1832 | 148.6/s |

- **Inside the application** (Actuator `http.server.requests`), the same calls took 472, 449 and 355 ms on average. The rest of JMeter's time is spent outside the application, mostly waiting for the shared CPU.
- **Requests were waiting for database connections.** Hikari's 10 connections were all in use, with up to 189 requests waiting. Order history uses an index and reads a few rows, so its 355 ms is that wait, not the query. A bigger pool did not help ([pool size](#connection-pool-size)).
- **Caveats:**
  - Logins use the password grant on a load-test client, not the email-code login real users have.
  - Stock was not checked for lost updates after the run.

## Indexes and query config (#134)

`perf/explain/explain.sql`, `EXPLAIN (ANALYZE, BUFFERS)`, warm run, application stopped.

| Query | Before | After (V19) |
|---|---|---|
| Stale `PLACED` orders (auto-reject job) | Seq Scan, 42.6 ms | `idx_orders_placed_created`, 0.30 ms |
| Restaurant active-order check | Seq Scan, 36.0 ms | `idx_orders_restaurant_created`, 3.0 ms |
| Customer order history, first page | Index Scan, 0.063 ms | unchanged |

- **The active-order check is still not constant-time.** It reads all of a restaurant's orders (10,015 here) because the status is filtered after the index. `(restaurant_id, order_status)` would fix that if needed.
- **Writes pay a small cost.** Each order insert and status change now maintains two more indexes; this was not measured.
- **SQL logging** is on for the local, dev and docker profiles only. Queries over 100 ms are logged everywhere, as `org.hibernate.SQL_SLOW`.

## Query counts (#134)

JDBC statements per request, small → large data, pinned by tests.

| Read | Before | After |
|---|---|---|
| Order details (1 → 3 lines) | 5 → 5 | 5 → 5 |
| Order history (1 → 5 orders) | 4 → 4 | 4 → 4 |
| List restaurants (1 → 5) | 2 → 2 | 2 → 2 |
| View cart (1 → 3 lines) | 5 → 7 | 3 → 3 |

- **View cart had an N+1:** one select per line, for its menu item. An entity graph on `CartRepository.findByIdAndCustomer_Id` fixes it, and checkout benefits too.
- **Not changed:**
  - The cart writes (`clearCart`, `removeCartItems`) read the cart through other methods.
  - The eager `Order.transaction` adds one select per order read.

## Restaurant dashboard (#137)

`dashboard.jmx` on a restaurant with ~9,100 orders this year, the application restarted per mode, after warm-up. Mean / p95 ms.

| Period (orders) | 1 thread: sequential | 1 thread: parallel | 10 threads: sequential | 10 threads: parallel |
|---|---|---|---|---|
| day (26) | 4.8 / 18 | 2.8 / 4 | 9.4 / 14 | 7.4 / 11 |
| week (175) | 5.0 / 17 | 2.9 / 4 | 6.6 / 10 | 5.7 / 8 |
| month (751) | 19.9 / 22 | 18.5 / 20 | 38.4 / 58 | 54.8 / 79 |
| year (9,110) | 25.7 / 28 | 20.6 / 22 | 52.2 / 79 | 73.7 / 96 |

- **One caller: parallel wins** by 1.5–5 ms. It waits only for the slowest of the three queries.
- **Ten callers: parallel loses on month and year.** The 3-thread executor queued the 30 queries, so the dashboard used at most 4 connections, against 9 in sequential mode.
- **Measured with scaffolding that is now gone.** A temporary property gave the sequential columns, and the parallel ones ran on a dedicated 3-thread executor. Both were removed as more than the dashboard needs: it now always runs in parallel on the common pool, with no cap on its connections.

## Remaining findings (#134)

### Restaurant list paging

`perf/explain/restaurants-paging.sql` runs Hibernate's own statements: first at the real 103 restaurants, then with 100,000 synthetic ones that are rolled back afterwards.

| Query | 103 restaurants | 100,103 restaurants |
|---|---|---|
| First page | 0.20 ms | 0.069 ms |
| Last full page (offset) | 0.19 ms | 123 ms (sorts every row, spills to disk) |
| Count | 0.085 ms | 35 ms |
| Last page by keyset (`id > last seen`) | 0.13 ms | 0.15 ms |

- **Over HTTP, at 103 restaurants**, a page takes 4.3–4.5 ms.
- **Offset paging stays.** Keyset would fix deep pages, but it removes the page totals from the public response, and 100k restaurants is not this application's scale.

### Insert batching

- **The inserts are not batched.** A two-line order sends one `insert into orders` and two separate `insert into order_items`.
- **They cannot be while the ids are IDENTITY:** "Hibernate will not be able to batch INSERT statements for the entities using the IDENTITY generation" (Hibernate user guide).
- **Not changed.** Switching to pooled sequences would need a migration and save N − 1 round trips per order, under 1 ms here.

### Connection pool size

`cart-order.jmx` with the pool at 10, 13 (cores × 2 + 1), 20, then 10 again, the application restarted each time. Mean / p90 ms.

| Pool | Add to cart | Place order | Order history | Pending max |
|---|---|---|---|---|
| 10 | 941 / 1609 | 749 / 1358 | 635 / 1265 | 189 |
| 13 | 930 / 1723 | 813 / 1604 | 654 / 1491 | 185 |
| 20 | 804 / 1549 | 680 / 1419 | 528 / 1219 | 176 |
| 10 (repeat) | 766 / 1322 | 698 / 1326 | 571 / 1149 | 189 |

- **Run-to-run noise was larger than the effect of pool size.** The two 10-connection runs differ by 175 ms. Against the worse of them, 20 connections were faster by only 15% (add to cart) and 9% (place order), short of the 20% bar.
- **The pool was not the limit.** Every size filled up with requests still waiting, so the likely limit is the shared CPU, which was not sampled.
- **The default of 10 stays.** Nothing caps the dashboard now: each request runs 3 queries at once, so a handful of simultaneous dashboard viewers can hold most of the pool.
