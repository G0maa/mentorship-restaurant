# Repository integration tests on Testcontainers

Salvaged from upstream PR #129, a mentorship task to practise unit, integration and end-to-end tests and to try Testcontainers.

## Scope

`@DataJpaTest` tests for `MenuRepository` and `MenuItemRepository`, each against a PostgreSQL 16 container that `support/PostgresContainerConfig` starts and Flyway migrates. They cover what the endpoint tests reach only indirectly:

- the soft-delete filters in the JPQL lookups (deleted item, deleted menu, deleted restaurant);
- the conditional stock update (`decrementStockIfAvailable` returns 0 and leaves stock alone when it cannot cover the quantity);
- the constraint names `MenuService.conflictOrRethrow` maps to 409s. `MenuRaceTest` mocks those names, so a renamed index would pass it and turn a race into a 500. Here the real schema raises them.

## Decisions

- **One container per test run, not per class.** The container is a `@Bean` with `@ServiceConnection`, so it lives as long as the cached Spring context and every class that imports the config shares it. A `@Container` static field per class would start one container per class.
- **`@ServiceConnection` overrides the local profile's datasource.** No `@DynamicPropertySource`, and no `@AutoConfigureTestDatabase(replace = NONE)`: Boot does not replace a service-connection datasource.
- **Flyway builds the schema; `ddl-auto` stays `validate`.** PR #129 set `create-drop` in `application-test.properties`, which applies to every test. Hibernate then rebuilt the schema after Flyway, without the migrations' defaults, partial indexes and cascades, and 320 of 532 tests failed.
- **Each test rolls back.** `@DataJpaTest` runs each test in one transaction on the test thread, so nothing a test seeds outlives it. This is unlike the endpoint tests, whose requests run on server threads and must clean up after themselves.
- **Seeding goes through the existing static SQL helpers** on `RestaurantEndpointTestSupport`, not `new Restaurant()`. Entities keep their protected no-args constructor (ADR 0005).

## Left out

- **The rest of PR #129.** `MenuControllerTest` repeated the use-case endpoint tests in `restaurant/menu/` with MockMvc. `MenuServiceTest` mocked the entities and checked branches HTTP already reaches. The testing rule keeps mocked unit tests for branches HTTP cannot reach, and `MenuRaceTest` covers the only such branch.
- **Moving the endpoint tests onto Testcontainers.** They still use the compose (local) or CI service database. Moving them would drop that dependency, but it changes every support base and CI, so it is a separate piece of work.
