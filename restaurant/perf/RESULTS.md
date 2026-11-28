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
