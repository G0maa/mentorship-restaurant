# Performance runs

The load test, the `EXPLAIN` runs and the dashboard timings need volume, so they run against a separate database, `restaurant_perf`, in the compose Postgres. The endpoint tests keep using the small `restaurant` database. Results go in [RESULTS.md](RESULTS.md).

Commands run from `restaurant/`.

## Perf database

1. Start Postgres and Keycloak, and create the database:

   ```bash
   docker compose up -d --wait postgres keycloak
   docker exec restaurant-postgres psql -U postgres -c 'CREATE DATABASE restaurant_perf'
   ```

2. Build the application and start it against `restaurant_perf`, so Flyway migrates it:

   ```bash
   ./mvnw -B -q package -DskipTests
   SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:55433/restaurant_perf \
   SPRING_JPA_SHOW_SQL=false \
   APP_SECURITY_SIGN_UP_CLIENTS=restaurant-swagger,restaurant-loadtest \
     java -XX:-UseContainerSupport -jar target/restaurant-0.0.1-SNAPSHOT.jar
   ```

   This is also how the application runs during a load test. `SPRING_JPA_SHOW_SQL=false` because logging every statement would dominate the timings; the extra sign-up client lets the load-test users become customers on their first request. `-XX:-UseContainerSupport` avoids a JDK 17.0.2 crash reading cgroup v2 that Actuator's processor metrics trigger; it is harmless on other JDKs.

3. Seed it (about 2½ minutes):

   ```bash
   docker exec -i restaurant-postgres psql -U postgres -d restaurant_perf -v ON_ERROR_STOP=1 -1 < perf/seed/seed.sql
   ```

   The script refuses to run against any other database, or twice.

What it adds, all with generated ids:

| Rows | |
|---|---|
| 100 restaurants | open, owned by `perf-owner-<n>@example.com`, one menu of 20 items each, stock 1,000,000 |
| 10,000 customers | `perf-customer-<n>@example.com`, one default address each |
| 1,000,000 orders | over the last 365 days: 85% `DELIVERED`, 10% `CANCELLED`, 5% `REJECTED`, 500 `PLACED` in the last 15 minutes |
| 3,000,000 order items | three per order |
| ~1,850,000 status-history rows | two per delivered order, one per rejected or cancelled order |
| 255,000 ratings | 30% of delivered orders |

None of these users can log in. The 500 `PLACED` orders are rejected by the stale-order job once the application has run past its cutoff; reseed if you need them.

## Keycloak setup

```bash
perf/jmeter/setup-keycloak.sh
```

It creates, through `kcadm.sh` in the Keycloak container (the realm file is untouched):

- the client `restaurant-loadtest`: public, password grant on, with the `restaurant-api` audience;
- 500 customers `loadtest-<n>@example.com`, all with the password `loadtest` and verified emails. They become customers in `restaurant_perf` on their first request, through the normal sign-up path;
- the restaurant owner `perf-owner-1@example.com` (same password), linked to the seeded owner of that email. A token with kitchen permissions is never signed up, so the script sets `user_keycloak_id` itself.

Running it again changes nothing. It needs the seeded database for the owner link.

Keycloak's brute-force protection is on: five wrong passwords lock a user out for a while. If a plan ran with a wrong password, fix it and clear the lockouts:

```bash
docker exec restaurant-keycloak /opt/keycloak/bin/kcadm.sh delete attack-detection/brute-force/users -r restaurant
```

## Running a plan

With the application running as in step 2 of *Perf database*:

```bash
perf/jmeter/run.sh login
```

It runs the plan in the `alpine/jmeter:5.6.3` image on the host network, so the token issuer stays `http://localhost:8180`. While it runs, it samples the connection pool from Actuator every second. It writes `perf/jmeter/out/<plan>/` (gitignored): `results.jtl`, the HTML report at `report/index.html`, and `actuator.txt` with the pool maxima and `http.server.requests` per endpoint. It ends by printing both summaries. Each run replaces its plan's folder, so the reports `RESULTS.md` cites are kept in `perf/reports/` as PDFs: the HTML report's summary page and its response-time percentiles chart.

Each plan runs 500 threads × 2 loops, started within one second, with thread *n* logging in as `loadtest-<n>@example.com`. Override with JMeter properties: `perf/jmeter/run.sh login -Jthreads=5 -Jloops=1 -Jrampup=10`.

- `login.jmx`: Keycloak's password grant on the `restaurant-loadtest` client. That is not the email-code login people use; there is no password login for them.
- `cart-order.jmx`: needs the menu items first, since their ids come from the seed:

  ```bash
  perf/jmeter/export-items.sh && perf/jmeter/run.sh cart-order
  ```

  A setUp group (500 threads, 30 s ramp-up) logs each user in, makes their first request, which signs them up, and adds an address. Then the main group logs in once per thread, and each loop adds one item to the cart, places a cash-on-delivery order and reads the order history. Each thread orders from one restaurant (about five threads per restaurant) and adds a different item on each loop. A failed order leaves its item in the cart, and the next loop's add then neither duplicates it nor mixes restaurants.

  To compare connection pool sizes, start the application with `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=<n>` added to the step 2 command, restarting it before each run (Actuator's counters accumulate), and copy `perf/jmeter/out/cart-order/` aside after each.

- `dashboard.jmx`: the restaurant dashboard as `perf-owner-1@example.com`, whose restaurant id the plan takes as `restaurantId`:

  ```bash
  docker exec restaurant-postgres psql -U postgres -d restaurant_perf -Atc \
    "SELECT r.restaurant_id FROM restaurants r JOIN users u USING (user_id) WHERE u.user_email = 'perf-owner-1@example.com'"
  perf/jmeter/run.sh dashboard -JrestaurantId=<id>
  ```

  A setUp thread logs in once and shares the token: ten threads logging in as the same user at once trip Keycloak's brute-force protection. Then one thread group per period (`day`, `week`, `month`, `year`), run one after another, each 10 threads × 50 loops (`-Jthreads`, `-Jloops`). RESULTS.md warms up with `-Jloops=20` and measures latency with `-Jthreads=1 -Jloops=200`; the token is fetched once, so keep a run inside Keycloak's 5-minute token lifespan.

Actuator's request counts accumulate from startup. Restart the application before a run you want to record.

## Query plans

`perf/explain/explain.sql` runs `EXPLAIN (ANALYZE, BUFFERS)` twice (keep the second, warm-cache run) for the three order queries the indexes serve: the stale `PLACED` orders the auto-reject job scans, the restaurant active-order check, and a customer's first page of order history. It picks the restaurant and customer with the most orders itself, and refuses to run against any database but `restaurant_perf`.

```bash
mkdir -p perf/explain/out && docker exec -i restaurant-postgres psql -U postgres -d restaurant_perf -v ON_ERROR_STOP=1 < perf/explain/explain.sql > perf/explain/out/before.txt
```

To capture the "after" plans, start the application once so V19 creates the indexes, stop it, run `docker exec restaurant-postgres psql -U postgres -d restaurant_perf -c 'ANALYZE orders'`, then rerun the command above with `after.txt` as the output file.

Stop the application first: its stale-order job and connection pool disturb the timings. The stale section first `UPDATE`s 1,000 `DELIVERED` orders to `PLACED` so the plan has rows to find; that runs inside a transaction that is rolled back, so the data is unchanged.

`perf/explain/restaurants-paging.sql` does the same for `GET /api/v1/restaurants`: Hibernate's first-page, last-page and count statements plus a keyset equivalent, on the real rows and again on 100,000 synthetic restaurants inserted in a transaction that is rolled back. Stop the application first here too.

```bash
mkdir -p perf/explain/out && docker exec -i restaurant-postgres psql -U postgres -d restaurant_perf -v ON_ERROR_STOP=1 < perf/explain/restaurants-paging.sql > perf/explain/out/restaurants-paging.txt
```

The HTTP side, with the application running (the endpoint is public, so no token); run it twice and keep the second:

```bash
for p in 0 1; do for i in $(seq 100); do curl -s -o /dev/null -w '%{time_total}\n' "http://localhost:8080/api/v1/restaurants?size=50&page=$p"; done | awk '{s+=$1} END {printf "page %s mean %.1f ms\n", '"$p"', s/NR*1000}'; done
```

## Reset

Stop the application, then:

```bash
docker exec restaurant-postgres psql -U postgres -c 'DROP DATABASE restaurant_perf'
```

and start again from step 1. Keycloak lives in the `restaurant` database, so the load-test client and users survive; run `perf/jmeter/setup-keycloak.sh` again to link the owner to the new seed.
