# Mentorship tasks

Umbrella: [upstream #132](https://github.com/msmohammed0077-cmd/mentorship-restaurant/issues/132).

## ✅ Testcontainers repository tests

- PR: [G0maa#1](https://github.com/G0maa/mentorship-restaurant/pull/1) (replaces [upstream #129](https://github.com/msmohammed0077-cmd/mentorship-restaurant/pull/129))
- Design: [repository-integration-tests](./designs/2026-11-28-repository-integration-tests-design.md)
- Container: [`PostgresContainerConfig`](../src/test/java/com/mentorship/restaurant/support/PostgresContainerConfig.java)
- Tests: [`MenuRepositoryTest`](../src/test/java/com/mentorship/restaurant/restaurant/repository/MenuRepositoryTest.java), [`MenuItemRepositoryTest`](../src/test/java/com/mentorship/restaurant/restaurant/repository/MenuItemRepositoryTest.java)
- Dependencies: [`pom.xml`](../pom.xml)

## 🔍 Performance

Design: [performance-tasks](./designs/2026-11-28-performance-tasks-design.md). All work is done and the PRs are in review. They are stacked, each on the previous one: merge bottom-up (#3 → #4 → #6 → #7 → #8 → #9), retargeting the next PR to `main` after each merge, and check that V19 is still free on `main` before merging #6.

1. Actuator — [#135](https://github.com/msmohammed0077-cmd/mentorship-restaurant/issues/135) — 🔍 PR [G0maa#3](https://github.com/G0maa/mentorship-restaurant/pull/3) · [ActuatorEndpointTest](../src/test/java/com/mentorship/restaurant/config/ActuatorEndpointTest.java) · [RESULTS.md § Actuator](../perf/RESULTS.md#actuator-135)
2. Seed + JMeter load test — [#133](https://github.com/msmohammed0077-cmd/mentorship-restaurant/issues/133) — 🔍 PR [G0maa#4](https://github.com/G0maa/mentorship-restaurant/pull/4) · [perf README](../perf/README.md) · [seed.sql](../perf/seed/seed.sql) · [JMeter plans and scripts](../perf/jmeter/) · [RESULTS.md § Load test](../perf/RESULTS.md#load-test-133)
3. Query performance — [#134](https://github.com/msmohammed0077-cmd/mentorship-restaurant/issues/134) — 🔍 PR [G0maa#6](https://github.com/G0maa/mentorship-restaurant/pull/6) · [V19](../src/main/resources/db/migration/V19__add_order_indexes.sql) · [explain.sql](../perf/explain/explain.sql) · [RESULTS.md § Indexes](../perf/RESULTS.md#indexes-and-query-config-134) · PR [G0maa#7](https://github.com/G0maa/mentorship-restaurant/pull/7) · [QueryCounter](../src/test/java/com/mentorship/restaurant/support/QueryCounter.java) · [RESULTS.md § Query counts](../perf/RESULTS.md#query-counts-134) · PR [G0maa#9](https://github.com/G0maa/mentorship-restaurant/pull/9) · [restaurants-paging.sql](../perf/explain/restaurants-paging.sql) · [RESULTS.md § Remaining findings](../perf/RESULTS.md#remaining-findings-134)
4. Restaurant dashboard (CompletableFuture) — [#137](https://github.com/msmohammed0077-cmd/mentorship-restaurant/issues/137) — 🔍 PR [G0maa#8](https://github.com/G0maa/mentorship-restaurant/pull/8) · [use-case](./use-cases/order-management/restaurant-dashboard/restaurant-dashboard.md) · [OrderDashboardEndpointTest](../src/test/java/com/mentorship/restaurant/order/OrderDashboardEndpointTest.java) · [RESULTS.md § Dashboard](../perf/RESULTS.md#restaurant-dashboard-137)
