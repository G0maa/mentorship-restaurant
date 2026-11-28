# Performance tasks: Actuator, load test, query performance, dashboard

**Status:** done. Implemented by G0maa#3, #4, #6, #7, #8 and #9, all merged on 2026-11-28; results in [`perf/RESULTS.md`](../../perf/RESULTS.md), progress in [mentorship-tasks](../mentorship-tasks.md).

Four mentorship tasks from upstream #132 "Session 19 Tasks": #135 Spring Actuator, #133 JMeter load test, #134 Test Query Performance, #137 Enhance performance using CompletableFuture [dashboard]. The issues have no bodies; the brief came through the mentorship chat.

## Intent

Pass each task with the least work that clearly meets it, and do shared work once: one seeded database serves the load test, the query measurements and the dashboard. Every PR leaves the mentor something to read, so work can stop after any PR and the results so far still make sense on their own.

## Goals

- Actuator gives health, metrics and loggers, without leaking secrets outside local runs.
- Two JMeter test plans covering login, add to cart and place order: 1000 requests, 500 concurrent users each.
- Query performance shown with numbers: `EXPLAIN ANALYZE` before and after, and query counts.
- A restaurant dashboard whose independent aggregates run in parallel with `CompletableFuture`, for a chosen period.
- One mentor-facing report, `restaurant/perf/RESULTS.md`, that each PR adds a section to.

## Non-goals

- Fixing what the load test finds. Failures at 500 concurrent users are findings for the report. Pool sizing is looked at only in the optional PR 5.
- Production monitoring: no Prometheus, Grafana or tracing.
- Load-testing the real email-code login.
- Caching, read replicas, `pg_stat_statements`.
- A request log. Actuator's `httpexchanges` is enough for looking at recent requests locally.

## Anti-goals

- Seeding the database the endpoint tests use. They run against the compose database (only the repository tests use Testcontainers), and a million rows there would slow them and break assertions about counts.
- Exposing `env`, `heapdump` or `configprops` on any profile.
- Changing `keycloak/realm-restaurant.json` for the load test.

## Approaches considered

**JMeter login.** (a) A script creates, through Keycloak's admin CLI, a client with password login and load-test users with passwords; the realm file stays untouched. (b) Script the real email-code flow, fetching each code from Mailpit's API. (c) Pre-signed tokens. **Picked (a):** fast to build. It tests Keycloak's password login rather than the email-code login, which the report says. (b) is days of work; (c) tests no login at all.

**Seeding.** (a) Plain SQL with `generate_series`. (b) A Java generator with fake data. **Picked (a):** a million rows in seconds, no code to maintain. (b) gives nicer-looking data at much higher cost.

**Request visibility.** Actuator's `httpexchanges` on local only. The Tomcat access log and Spring's request-logging filter were considered and dropped by the user.

## The perf database

Everything in PRs 2–6 that needs volume runs against a separate database, `restaurant_perf`, in the compose Postgres container. `restaurant/perf/README.md` documents the steps:

1. Create the database (`CREATE DATABASE restaurant_perf`).
2. Start the application against it (`SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:55433/restaurant_perf`), so Flyway migrates it.
3. Run `restaurant/perf/seed/seed.sql` against it.

Keycloak stays in the `keycloak` schema of the `restaurant` database and is unaffected. Resetting means dropping `restaurant_perf` and starting again.

**Seed volume**, all with default identity ids (no explicit ids, so no identity resync is needed):

| Table | Rows | Notes |
|---|---|---|
| users + restaurants | ~100 | `restaurant_is_open = true` (a flag; there are no opening hours), with menus and items; item stock high enough for the load test |
| users + customers | ~10,000 | each with one address |
| orders | ~1,000,000 | spread evenly over the last 365 days, across restaurants and customers, with a realistic status mix: mostly `DELIVERED`, some `REJECTED`/`CANCELLED`, a few recent `PLACED` |
| order_items | ~3 per order | |
| order_status_history | ~2 per order | |
| order_ratings | ~30% of delivered orders | |

The seed users get no `user_keycloak_id`. Nobody logs in as them; they exist for volume. The load-test users are created separately (PR 2).

## PR split

Each PR is a branch on the fork, stacked on the previous PR's branch (see Order), named `feat/GH-<issue>-<slug>`, and adds its section to `RESULTS.md`. Each gets its own implementation plan, written in a fresh session.

**Progress lives in `restaurant/.docs/mentorship-tasks.md`.** Each PR updates its entry in the Performance section: the PR link, its status (⏳ in progress, ✅ merged), and links to the files it added (scripts, test plans, tests, the `RESULTS.md` section). The section's heading becomes ✅ when the last PR it needs is merged.

### Order

One PR at a time, in this order: PR 1, PR 2, PR 3, PR 4, PR 6, then PR 5 if wanted. The PRs are stacked: each branches off the previous PR's branch and targets it, and the user reviews them all together. Each gets its own session.

**Why not in parallel:** it saves little time. The JMeter runs, `EXPLAIN ANALYZE` and the dashboard timings share one machine and must run one at a time anyway, and every PR waits on the user's review. Parallel sessions would also burn usage faster and share the compose test database, and PR 1 and PR 3 edit the same properties files.

**The exception:** PR 4 shares nothing with the others (no seed, no properties, no measurements). If a deadline is close, it can run alongside PR 1 or PR 2 in its own worktree.

### PR 1: Actuator (#135)

- Add `spring-boot-starter-actuator`. The reason goes in the commit message and this doc: the task asks for it, and PRs 2 and 6 read its metrics.
- `application.properties` exposes `health` only. `application-local.properties` (which `dev` imports) and `application-docker.properties` also expose `metrics`, `loggers` and `httpexchanges`. Any other profile gets health only by default. `env`, `heapdump` and `configprops` are never exposed.
- `httpexchanges` needs an `HttpExchangeRepository` bean: `InMemoryHttpExchangeRepository`, registered only on the local, dev and docker profiles.
- `/actuator/health` is public: `@PublicEndpoint` doesn't apply (the handler isn't ours), so it goes in `SecurityConfig.PUBLIC_PATHS`. The other actuator endpoints need a valid token. They need no permission, because they're only exposed locally.
- An unexposed actuator path answers 404, through a `NoResourceFoundException` handler in `GlobalExceptionHandler`. Before it, any path with no handler fell into the catch-all 500.
- Confirm that `EndpointSecurityVerifier` ignores actuator handlers. If it doesn't, exclude them there.
- **`HealthController` is removed**; `/actuator/health` replaces `GET /api/v1/health`, and it also checks the database. That PR also updates whatever pointed at the old endpoint:
  - `HealthResponse` and `HealthEndpointTest` go;
  - `/api/v1/health` leaves `PUBLIC_PATHS` and `EndpointAuthorizationTest`;
  - `BearerTokenEndpointTest` uses `/actuator/health` as its public endpoint;
  - `OpenApiDocsEndpointTest` loses its health assertion (actuator endpoints aren't in the OpenAPI docs);
  - `CLAUDE.md` drops `HealthController` as the hand-written-constructor exception, and `README.md` drops its link.
  - `@PublicEndpoint` stays for future public endpoints.
- Tests: health returns 200 without a token; metrics returns 401 without a token and 200 with one. Tests run with `local` active (`spring.profiles.default`, `@ActiveProfiles({"local", "test"})`), so they inherit its exposure; the test properties add nothing.
- `RESULTS.md`: one paragraph on what is exposed where.

### PR 2: Seed and JMeter load test (#133)

- `restaurant/perf/seed/seed.sql` and the perf-database steps above.
- `restaurant/perf/jmeter/setup-keycloak.sh`: uses `kcadm.sh` inside the Keycloak container to create the `restaurant-loadtest` client (public, direct access grants on) and 500 load-test users with a known password and verified emails, one per JMeter thread: a customer has one cart, so threads sharing a user would collide on it and measure the test plan instead of the application. Idempotent: running it twice changes nothing.
- On their first request the load-test users become customers through the existing sign-up path. That needs the load-test client in `app.security.sign-up-clients`, set through the environment for the perf run only (`APP_SECURITY_SIGN_UP_CLIENTS=restaurant-swagger,restaurant-loadtest`). The committed default doesn't change.
- **Plan 1, `login.jmx`:** 500 threads, 2 loops each (1000 requests), against Keycloak's token endpoint with the password grant, thread *n* logging in as load-test user *n*.
- **Plan 2, `cart-order.jmx`:**
  - A setUp thread group logs each load-test user in, makes the sign-up request and creates an address.
  - The main thread group, 500 threads × 2 loops, runs add to cart → place order with `CASH_ON_DELIVERY`. Each iteration adds an item the cart doesn't already hold, so `CartItemAlreadyExistsException` isn't hit by design.
  - It also reads order history and the dashboard once PR 6 exists. PR 6 adds that request to the plan. This is the part the million rows affect; the three named flows mostly don't read large tables.
- The script also creates one restaurant-owner load-test user with the `RESTAURANT_OWNER` realm role, for PR 6's dashboard request. A token with a kitchen permission is never signed up automatically, so the script sets that user's Keycloak id as `user_keycloak_id` on one seeded restaurant owner's `users` row in `restaurant_perf`.
- Run with the JMeter Docker image in non-GUI mode. The `.jmx` files and scripts are committed. The menu-item CSV the cart plan reads is generated from `restaurant_perf` (the seed's ids come from identity columns), and it, the `.jtl` and the HTML report are gitignored.
- During the run, record Actuator readings: `http.server.requests` per endpoint, and `hikaricp.connections.active` and `.pending`.
- `RESULTS.md`, per plan: throughput, average/p90/p99 latency, error rate with the main error causes, and the Actuator readings. Also the caveat that login means Keycloak's password grant.

### PR 3: Indexes and query config (#134, part 1; exit point 1)

- One migration (next free `V` number at merge time):
  - `orders (restaurant_id, order_created_at)`, for delete-restaurant's active-order check and the dashboard. `orders.restaurant_id` has no index today.
  - A partial index `orders (order_created_at) WHERE order_status = 'PLACED'`, for `findStalePlacedOrderIds`.
- `spring.jpa.show-sql` and `format_sql` move from `application.properties` to `application-local.properties` (which `dev` imports) and `application-docker.properties`, which does not import local.
- Slow-query logging: `hibernate.log_slow_query=100` (Hibernate 7's name for it; logged at `INFO` on `org.hibernate.SQL_SLOW`).
- `RESULTS.md`: `EXPLAIN (ANALYZE, BUFFERS)` before and after on the perf database for the stale-order query and the restaurant active-order check, plus the order-history query to show its existing index is used.

### PR 4: Query-count tests (#134, part 2; exit point 2)

- Turn on Hibernate statistics in the test profile only.
- A query-count assertion for the main reads: order details, order history, list restaurants and view cart. Each must run a fixed number of queries whatever the number of rows. Where these fit (extending the existing endpoint tests vs. a new class) is left to the plan.
- Fix any N+1 the tests find, inside this PR.
- `RESULTS.md`: query counts before and after.

### PR 5: Remaining findings (#134, part 3; optional)

- Deep-page timing of `GET /restaurants` on the perf database (offset paging plus `count(*)`). Switch to keyset paging only if the numbers justify it; otherwise just report them.
- Batch inserts: identity primary keys stop Hibernate batching create-order's lines. Report it; no change.
- Connection pool size: a recommendation from PR 2's `hikaricp.connections.pending` readings, optionally applied and re-run.

### PR 6: Restaurant dashboard (#137)

- **Endpoint:** `GET /api/v1/orders/dashboard?restaurantId={id}&period=day|week|month|year`, with `period` defaulting to `day`. It's restaurant-side, so it takes `?restaurantId` and checks `RestaurantService.ensureOwnedBy(restaurantId, caller.userId())`, like the other restaurant-side endpoints. It lives in the order domain, because the figures are order data.
- **Permission:** `order.read`, which needs no realm change. A customer holds it but fails the ownership check.
- **Periods** are calendar periods in Cairo time (`Africa/Cairo`, fixed in code: every restaurant is in Cairo): today, this week from Monday, this month from the 1st, this year from 1 January. The period runs from its start to now.
- **Figures**, each one aggregate query in a repository (`GROUP BY` / `SUM` / `AVG` in SQL, never loading orders):
  - order count per status for orders created in the period;
  - revenue: sum of `order_total` of `DELIVERED` orders created in the period;
  - average `order_rating_score` and rating count, for orders created in the period (joined on `order_created_at`, not the rating's own timestamp).
- **Parallelism:** the ownership check runs first, on the request thread. Then the three queries run with `CompletableFuture.supplyAsync` on the common pool and are joined. A dedicated 3-thread executor was measured and then dropped as more machinery than the dashboard needs: it capped the dashboard's connections, at the cost of latency under load. The security context isn't needed on the worker threads, because the check has already run.
- **Transactions:** the use-case method is deliberately not `@Transactional`, unlike the other use-cases. An outer transaction would hold one connection idle while the three queries each take their own. Each query method carries `@Transactional(readOnly = true)`: Spring Data gives declared `@Query` methods no transaction by default. A comment on the method says why.
- **Comparison:** the before/after measurement used a temporary property, `app.dashboard.parallel`, to run the three queries one after another; it was removed once `RESULTS.md` was written.
- **Tests:** end-to-end, covering the happy path for one period with seeded orders, `period` defaulting to `day`, someone else's restaurant, a missing permission, and an invalid `period` (400). Plus the row in `EndpointAuthorizationTest`.
- **Use-case spec:** the dashboard is a use-case, so it gets `restaurant/.docs/use-cases/order-management/restaurant-dashboard/restaurant-dashboard.md` in this PR.
- `RESULTS.md`: sequential vs parallel latency per period on the perf database, from a short JMeter run. Also an honest note if parallel isn't faster for short periods.

## Left to the builder

- Exact seed distributions, item counts and the address/menu shapes, within the volumes above.
- The JMeter ramp-up, timers and assertions.
- The executor's pool size for the dashboard (small, single digits).
- The JSON shape of the dashboard response, following the existing `@Data` response classes and snake_case.
- `RESULTS.md` layout.
