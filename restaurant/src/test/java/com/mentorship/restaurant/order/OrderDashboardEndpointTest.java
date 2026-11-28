package com.mentorship.restaurant.order;

import static org.springframework.http.HttpHeaders.AUTHORIZATION;

import com.mentorship.restaurant.order.model.request.DashboardPeriod;
import com.mentorship.restaurant.support.RestaurantEndpointTestSupport;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class OrderDashboardEndpointTest extends RestaurantEndpointTestSupport {

  private static final String DASHBOARD = "/api/v1/orders/dashboard?restaurantId={r}&period={p}";
  private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");

  @Override
  protected String emailPrefix() {
    return "dashboard.";
  }

  @Test
  void reportsThisWeeksFiguresForTheOwnersRestaurant() {
    long restaurant = insertRestaurant("Dashboard Grill", email("owner"), true);
    long other = insertRestaurant("Other Grill", email("other"), true);
    OffsetDateTime now = OffsetDateTime.now();
    OffsetDateTime beforeWeek =
        DashboardPeriod.WEEK.startAt(ZonedDateTime.now(CAIRO)).minusMinutes(1);
    insertRating(insertOrderAt(restaurant, "DELIVERED", "100.00", now), 5);
    insertRating(insertOrderAt(restaurant, "DELIVERED", "50.50", now), 4);
    insertOrderAt(restaurant, "REJECTED", "370.00", now);
    insertOrderAt(restaurant, "PLACED", "370.00", now);
    insertRating(insertOrderAt(restaurant, "DELIVERED", "999.00", beforeWeek), 1);
    insertRating(insertOrderAt(other, "DELIVERED", "777.00", now), 1);

    asRestaurantOwner(restaurant)
        .get()
        .uri(DASHBOARD, restaurant, "week")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.restaurant_id")
        .isEqualTo((int) restaurant)
        .jsonPath("$.period")
        .isEqualTo("week")
        .jsonPath("$.orders_by_status.DELIVERED")
        .isEqualTo(2)
        .jsonPath("$.orders_by_status.REJECTED")
        .isEqualTo(1)
        .jsonPath("$.orders_by_status.PLACED")
        .isEqualTo(1)
        .jsonPath("$.orders_by_status.CANCELLED")
        .isEqualTo(0)
        .jsonPath("$.order_count")
        .isEqualTo(4)
        .jsonPath("$.revenue")
        .isEqualTo(150.5)
        .jsonPath("$.average_rating")
        .isEqualTo(4.5)
        .jsonPath("$.rating_count")
        .isEqualTo(2);
  }

  @Test
  void defaultsToToday() {
    long restaurant = insertRestaurant("Dashboard Grill", email("owner"), true);
    OffsetDateTime beforeToday =
        DashboardPeriod.DAY.startAt(ZonedDateTime.now(CAIRO)).minusMinutes(1);
    insertOrderAt(restaurant, "DELIVERED", "100.00", OffsetDateTime.now());
    insertOrderAt(restaurant, "DELIVERED", "100.00", beforeToday);

    asRestaurantOwner(restaurant)
        .get()
        .uri("/api/v1/orders/dashboard?restaurantId={r}", restaurant)
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.period")
        .isEqualTo("day")
        .jsonPath("$.order_count")
        .isEqualTo(1)
        .jsonPath("$.period_start")
        .value(
            String.class,
            start -> {
              if (!start.startsWith(LocalDate.now(CAIRO).toString())) {
                throw new AssertionError("period_start " + start);
              }
            });
  }

  @Test
  void acceptsThePeriodInAnyCase() {
    long restaurant = insertRestaurant("Dashboard Grill", email("owner"), true);

    asRestaurantOwner(restaurant)
        .get()
        .uri(DASHBOARD, restaurant, "WEEK")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.period")
        .isEqualTo("week");
  }

  @Test
  void reportsZerosForARestaurantWithNoOrders() {
    long restaurant = insertRestaurant("Dashboard Grill", email("owner"), true);

    asRestaurantOwner(restaurant)
        .get()
        .uri(DASHBOARD, restaurant, "year")
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.order_count")
        .isEqualTo(0)
        .jsonPath("$.orders_by_status.DELIVERED")
        .isEqualTo(0)
        .jsonPath("$.revenue")
        .isEqualTo(0)
        .jsonPath("$.average_rating")
        .isEmpty()
        .jsonPath("$.rating_count")
        .isEqualTo(0);
  }

  @Test
  void refusesAnotherOwnersRestaurant() {
    long restaurant = insertRestaurant("Dashboard Grill", email("owner"), true);
    long other = insertRestaurant("Other Grill", email("other"), true);

    asRestaurantOwner(other)
        .get()
        .uri(DASHBOARD, restaurant, "day")
        .exchange()
        .expectStatus()
        .isForbidden()
        .expectBody()
        .jsonPath("$.message")
        .isEqualTo("Restaurant belongs to another owner");
  }

  @Test
  void refusesACustomer() {
    long restaurant = insertRestaurant("Dashboard Grill", email("owner"), true);

    asRole("CUSTOMER")
        .get()
        .uri(DASHBOARD, restaurant, "day")
        .exchange()
        .expectStatus()
        .isForbidden()
        .expectBody()
        .jsonPath("$.message")
        .isEqualTo("Restaurant belongs to another owner");
  }

  @Test
  void refusesATokenWithoutOrderRead() {
    long restaurant = insertRestaurant("Dashboard Grill", email("owner"), true);
    String token =
        jwts.tokenWithPermissions(ownerKeycloakIdOf(restaurant), List.of("order.accept"));

    client
        .get()
        .uri(DASHBOARD, restaurant, "day")
        .header(AUTHORIZATION, "Bearer " + token)
        .exchange()
        .expectStatus()
        .isForbidden()
        .expectBody()
        .jsonPath("$.message")
        .isEqualTo("Access denied");
  }

  @Test
  void rejectsAnUnknownPeriod() {
    long restaurant = insertRestaurant("Dashboard Grill", email("owner"), true);

    asRestaurantOwner(restaurant)
        .get()
        .uri(DASHBOARD, restaurant, "hour")
        .exchange()
        .expectStatus()
        .isBadRequest()
        .expectBody()
        .jsonPath("$.message")
        .isEqualTo("period is not a valid value");
  }
}
