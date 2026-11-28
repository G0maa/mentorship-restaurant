# Goal

**Access:** a bearer token with `order.read`.

Issue [#137](https://github.com/msmohammed0077-cmd/mentorship-restaurant/issues/137).

Let a restaurant owner see how their restaurant is doing over the current day, week, month or year:
orders by status, revenue and customer ratings.

## Actor

Restaurant owner, acting for one of their restaurants.

## Preconditions

1. The restaurant exists and the caller owns it.

## Business Rules

1. **Periods are calendar periods in `app.dashboard.zone`** (`Africa/Cairo`). Each starts at midnight
   on the first day of the period and runs up to now:
   - `day`: today.
   - `week`: the Monday of this week (weeks start on Monday).
   - `month`: the 1st of this month.
   - `year`: 1 January.
2. **`period` defaults to `day`** and is case-insensitive. Any other value is a 400.
3. **Orders by status** counts every order of the restaurant created since the period start, grouped
   by status. All eight statuses are always present, with 0 where there are none.
4. **`order_count`** is the sum of `orders_by_status`, so it includes rejected and cancelled orders.
5. **`revenue`** is the sum of `total` over the restaurant's `DELIVERED` orders created since the
   period start. It is 0 when there are none.
6. **`average_rating` and `rating_count`** cover the ratings whose order was created since the period
   start. The filter is on the order's creation time, not the rating's own. `average_rating` is `null`
   when there are no ratings.
7. **The ownership check runs first.** `period` is parsed when the request binds, so a bad value is a
   400 before anything else. Then `RestaurantService.ensureOwnedBy` runs, and only then do any of the
   queries run.
8. **Parallel or sequential, same result.** `app.dashboard.parallel=true` (the default) runs the three
   queries at once on the `dashboard-` executor (three threads). `false` runs them one after another on
   the request thread. The use-case method is not `@Transactional`: each query takes its own read-only
   transaction, so no connection is held idle while the others run.

## API

```http
GET /api/v1/orders/dashboard?restaurantId=1&period=week
Authorization: Bearer <token>
```

`restaurantId` is required. `period` is optional: `day` (default), `week`, `month` or `year`.

```json
{
  "restaurant_id": 1,
  "period": "week",
  "period_start": "2026-11-23T00:00:00+02:00",
  "orders_by_status": {
    "PLACED": 2,
    "ACCEPTED": 1,
    "REJECTED": 0,
    "PREPARING": 1,
    "READY_FOR_PICKUP": 0,
    "PICKED_UP": 1,
    "DELIVERED": 9,
    "CANCELLED": 1
  },
  "order_count": 15,
  "revenue": 412.50,
  "average_rating": 4.5,
  "rating_count": 4
}
```

Errors:

- **400** `restaurantId is required` when `restaurantId` is missing.
- **400** `restaurantId is not a valid value` when `restaurantId` is not a number.
- **400** `period is not a valid value` when `period` is not one of the four values.
- **403** `Access denied` when the token lacks `order.read`.
- **403** `Restaurant belongs to another owner` when the caller does not own the restaurant. This
  includes a customer's token. A restaurant that does not exist gets the same 403, because the
  ownership check does not reveal whether a restaurant exists.

## Main Success Scenario

1. Owner requests the dashboard for a restaurant and period.
2. System checks the caller owns the restaurant.
3. System works out the period start in `app.dashboard.zone`.
4. System runs the three queries: orders by status, delivered revenue, and rating summary.
5. System returns the figures, with `orders_by_status` filled for all eight statuses.

## Exception Flows

- **`restaurantId` missing:** 400.
- **`restaurantId` not a number:** 400 "restaurantId is not a valid value".
- **`period` not one of the four values:** 400.
- **Token lacks `order.read`:** 403 "Access denied".
- **Restaurant not owned by the caller, or not existing:** 403 "Restaurant belongs to another owner".
- **Restaurant with no orders or ratings:** 200 with zeros, and `average_rating` null.

## Diagram

```mermaid
sequenceDiagram
    actor Owner
    participant Controller as OrderDashboardController
    participant Service as OrderDashboardService
    participant Restaurant as RestaurantService
    participant Postgres

    Owner->>Controller: GET /api/v1/orders/dashboard?restaurantId&period
    Controller->>Service: viewDashboard(restaurantId, period, userId)
    Note over Service: request thread
    Service->>Restaurant: ensureOwnedBy(restaurantId, userId)
    Restaurant-->>Service: ok, or 403
    Service->>Service: period start in app.dashboard.zone
    par dashboard- thread 1
        Service->>Postgres: orders by status since start (read-only transaction)
        Postgres-->>Service: status counts
    and dashboard- thread 2
        Service->>Postgres: sum of DELIVERED totals since start (read-only transaction)
        Postgres-->>Service: revenue
    and dashboard- thread 3
        Service->>Postgres: rating average and count since start (read-only transaction)
        Postgres-->>Service: rating summary
    end
    Note over Service: request thread joins the three futures
    Service->>Service: OrderDashboardMapper.toResponse
    Service-->>Controller: OrderDashboardResponse
    Controller-->>Owner: 200 JSON
```

## Testing

- `OrderDashboardEndpointTest`: end-to-end over HTTP, with `app.dashboard.parallel=true` (the
  default). It covers the figures, the default period, the case-insensitive period, zeros for a
  restaurant with no orders, another owner's restaurant, a customer's token, a token without
  `order.read`, and an unknown period.
- `SequentialOrderDashboardEndpointTest`: runs the same cases with `app.dashboard.parallel=false`.
