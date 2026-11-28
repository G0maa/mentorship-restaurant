package com.mentorship.restaurant.support;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * Base for tests that need their own restaurants. Restaurants are inserted straight into the
 * database, so a test only makes the HTTP call it is actually testing.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@ActiveProfiles({"local", "test"})
public abstract class RestaurantEndpointTestSupport {

  @Autowired protected RestTestClient client;
  @Autowired protected JdbcTemplate jdbcTemplate;
  @Autowired protected JwtTestSupport jwts;

  /** {@code client} as the seeded admin, with an ADMIN token. */
  protected RestTestClient asAdmin() {
    return asRole("ADMIN");
  }

  /**
   * {@code client} with a {@code realmRole} token for the seeded admin's user, who owns no
   * restaurant: for permission checks, where who the caller is does not matter.
   */
  protected RestTestClient asRole(String realmRole) {
    return jwts.asUser(client, JwtTestSupport.ADMIN, realmRole);
  }

  /** {@code client} as the restaurant's owner, with a RESTAURANT_OWNER token. */
  protected RestTestClient asRestaurantOwner(long restaurantId) {
    return jwts.asRestaurantOwner(client, restaurantId);
  }

  /** The Keycloak id linked to the restaurant's user. */
  protected UUID ownerKeycloakIdOf(long restaurantId) {
    return jdbcTemplate.queryForObject(
        """
        SELECT u.user_keycloak_id FROM users u
        JOIN restaurants r ON r.user_id = u.user_id WHERE r.restaurant_id = ?
        """,
        UUID.class,
        restaurantId);
  }

  /**
   * Every user a test class creates has an email under this prefix, so cleanup can never reach a
   * seeded user. Must be unique per class.
   */
  protected abstract String emailPrefix();

  protected String email(String name) {
    return emailPrefix() + name + "@example.com";
  }

  @BeforeEach
  @AfterEach
  protected void deleteCreatedUsers() {
    // Orders first: orders.restaurant_id has no cascade, so deleting a restaurant that still has
    // orders fails the whole statement.
    jdbcTemplate.update(
        """
        DELETE FROM orders WHERE restaurant_id IN (
          SELECT restaurant_id FROM restaurants JOIN users USING (user_id) WHERE user_email LIKE ?
        )
        """,
        emailPrefix() + "%");
    // restaurants, and their menus and items, follow by ON DELETE CASCADE; so do the customers
    // insertOrder created, and their addresses.
    jdbcTemplate.update("DELETE FROM users WHERE user_email LIKE ?", emailPrefix() + "%");
  }

  /** Inserts a user, linked to a new Keycloak id, and its restaurant. Returns the restaurant id. */
  protected long insertRestaurant(String name, String email, boolean isOpen) {
    return insertRestaurant(jdbcTemplate, name, email, isOpen);
  }

  /**
   * {@link #insertRestaurant(String, String, boolean)}, static and public so tests on another base
   * (create-order's) can seed a restaurant. Its email must sit under that test's own prefix.
   */
  public static long insertRestaurant(
      JdbcTemplate jdbcTemplate, String name, String email, boolean isOpen) {
    Long restaurantId =
        jdbcTemplate.queryForObject(
            """
            WITH new_user AS (
              INSERT INTO users (user_name, user_email, user_keycloak_id)
              VALUES (?, ?, gen_random_uuid())
              RETURNING user_id
            )
            INSERT INTO restaurants
              (user_id, restaurant_name, restaurant_description, restaurant_is_open)
            SELECT user_id, ?, 'Test kitchen.', ? FROM new_user
            RETURNING restaurant_id
            """,
            Long.class,
            name,
            email,
            name,
            isOpen);
    if (restaurantId == null) {
      throw new IllegalStateException("Restaurant not created for " + email);
    }
    return restaurantId;
  }

  /**
   * Inserts a menu for the restaurant holding one item, stock 50 at 100.00. Returns the item id.
   * The codes derive from the restaurant id, so call it once per restaurant.
   */
  public static long insertMenuItem(JdbcTemplate jdbcTemplate, long restaurantId) {
    Long menuItemId =
        jdbcTemplate.queryForObject(
            """
            WITH new_menu AS (
              INSERT INTO menus (restaurant_id, menu_code, menu_category)
              VALUES (?, ?, 'Main')
              RETURNING menu_id
            )
            INSERT INTO menu_items
              (menu_id, menu_item_code, menu_item_name, menu_item_price, menu_item_stock)
            SELECT menu_id, ?, 'Test Dish', 100.00, 50 FROM new_menu
            RETURNING menu_item_id
            """,
            Long.class,
            restaurantId,
            "TEST-MENU-" + restaurantId,
            "TEST-ITEM-" + restaurantId);
    if (menuItemId == null) {
      throw new IllegalStateException("Menu item not created for restaurant " + restaurantId);
    }
    return menuItemId;
  }

  /**
   * Inserts an order at the restaurant, placed by a new customer under this class's prefix with a
   * default address. Returns the order id. Call it once per restaurant.
   */
  protected long insertOrder(long restaurantId, String status) {
    Long orderId =
        jdbcTemplate.queryForObject(
            """
            WITH new_user AS (
              INSERT INTO users (user_name, user_email, user_keycloak_id)
              VALUES ('Sara Youssef', ?, gen_random_uuid())
              RETURNING user_id
            ), new_customer AS (
              INSERT INTO customers (user_id) SELECT user_id FROM new_user
              RETURNING customer_id
            ), new_address AS (
              INSERT INTO addresses (
                customer_id, address_label, address_line, address_city, address_area,
                address_is_default
              )
              SELECT customer_id, 'Home', '12 Tahrir Street', 'Cairo', 'Dokki', TRUE
              FROM new_customer
              RETURNING customer_id, address_id
            )
            INSERT INTO orders
              (customer_id, restaurant_id, address_id, order_status, order_total, order_created_at)
            SELECT customer_id, ?, address_id, ?, 370.00, now() FROM new_address
            RETURNING order_id
            """,
            Long.class,
            email("customer." + restaurantId),
            restaurantId,
            status);
    if (orderId == null) {
      throw new IllegalStateException("Order not created for restaurant " + restaurantId);
    }
    return orderId;
  }

  /** {@link #insertOrder} with the given total and creation time, and a new customer per call. */
  protected long insertOrderAt(
      long restaurantId, String status, String total, OffsetDateTime createdAt) {
    Long orderId =
        jdbcTemplate.queryForObject(
            """
            WITH new_user AS (
              INSERT INTO users (user_name, user_email, user_keycloak_id)
              VALUES ('Sara Youssef', ?, gen_random_uuid())
              RETURNING user_id
            ), new_customer AS (
              INSERT INTO customers (user_id) SELECT user_id FROM new_user
              RETURNING customer_id
            ), new_address AS (
              INSERT INTO addresses (
                customer_id, address_label, address_line, address_city, address_area,
                address_is_default
              )
              SELECT customer_id, 'Home', '12 Tahrir Street', 'Cairo', 'Dokki', TRUE
              FROM new_customer
              RETURNING customer_id, address_id
            )
            INSERT INTO orders
              (customer_id, restaurant_id, address_id, order_status, order_total, order_created_at)
            SELECT customer_id, ?, address_id, ?, ?::numeric, ? FROM new_address
            RETURNING order_id
            """,
            Long.class,
            email("customer." + UUID.randomUUID()),
            restaurantId,
            status,
            total,
            createdAt);
    if (orderId == null) {
      throw new IllegalStateException("Order not created for restaurant " + restaurantId);
    }
    return orderId;
  }

  protected void insertRating(long orderId, int score) {
    jdbcTemplate.update(
        """
        INSERT INTO order_ratings (order_id, order_rating_score, order_rating_created_at)
        VALUES (?, ?, now())
        """,
        orderId,
        score);
  }

  protected void softDeleteRestaurant(long restaurantId) {
    softDeleteRestaurant(jdbcTemplate, restaurantId);
  }

  /** {@link #softDeleteRestaurant(long)}, static and public for tests on another base. */
  public static void softDeleteRestaurant(JdbcTemplate jdbcTemplate, long restaurantId) {
    jdbcTemplate.update(
        """
        UPDATE users SET user_deleted_at = now()
        WHERE user_id = (SELECT user_id FROM restaurants WHERE restaurant_id = ?)
        """,
        restaurantId);
  }

  /**
   * Inserts the restaurant's menu, coded {@code TEST-MENU-<restaurantId>}, with no items. Returns
   * the menu id. Not with {@link #insertMenuItem}, which inserts a menu of the same code.
   */
  protected long insertMenu(long restaurantId) {
    Long menuId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO menus (restaurant_id, menu_code, menu_category)
            VALUES (?, ?, 'Main')
            RETURNING menu_id
            """,
            Long.class,
            restaurantId,
            "TEST-MENU-" + restaurantId);
    if (menuId == null) {
      throw new IllegalStateException("Menu not created for restaurant " + restaurantId);
    }
    return menuId;
  }

  /** Inserts an item on the menu: stock 50 at 100.00. Returns the item id. */
  protected long insertItem(long menuId, String code, boolean isAvailable) {
    Long menuItemId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO menu_items (
              menu_id, menu_item_code, menu_item_name, menu_item_price, menu_item_stock,
              menu_item_is_available
            )
            VALUES (?, ?, 'Test Dish', 100.00, 50, ?)
            RETURNING menu_item_id
            """,
            Long.class,
            menuId,
            code,
            isAvailable);
    if (menuItemId == null) {
      throw new IllegalStateException("Menu item not created on menu " + menuId);
    }
    return menuItemId;
  }

  protected void softDeleteMenu(long menuId) {
    jdbcTemplate.update("UPDATE menus SET menu_deleted_at = now() WHERE menu_id = ?", menuId);
  }

  /** Static and public for the cart and order tests. */
  public static void softDeleteMenuItem(JdbcTemplate jdbcTemplate, long menuItemId) {
    jdbcTemplate.update(
        "UPDATE menu_items SET menu_item_deleted_at = now() WHERE menu_item_id = ?", menuItemId);
  }

  /** Static and public for the cart and order tests. */
  public static void setMenuItemAvailable(
      JdbcTemplate jdbcTemplate, long menuItemId, boolean isAvailable) {
    jdbcTemplate.update(
        "UPDATE menu_items SET menu_item_is_available = ? WHERE menu_item_id = ?",
        isAvailable,
        menuItemId);
  }
}
