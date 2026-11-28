package com.mentorship.restaurant.support;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.client.RestTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@ActiveProfiles({"local", "test"})
public abstract class CartEndpointTestSupport {

  protected static final long CUSTOMER_WITHOUT_CART = 3L;
  protected static final long KOFTA = 1L;
  protected static final long FALAFEL = 2L;
  protected static final long CLASSIC_BURGER = 4L;
  protected static final long WINGS = 7L;

  /** Every user a cart test creates has an email under this prefix, so cleanup is scoped. */
  protected static final String EMAIL_PREFIX = "cart.test.";

  @Autowired protected RestTestClient client;
  @Autowired protected JdbcTemplate jdbcTemplate;
  @Autowired protected JwtTestSupport jwts;

  @BeforeEach
  @AfterEach
  protected void resetCartFixtures() {
    // Requests run in the server's own transactions, so endpoint tests clean up explicitly.
    jdbcTemplate.update(
        "DELETE FROM cart_items WHERE cart_id IN (SELECT cart_id FROM carts WHERE customer_id = ?)",
        CUSTOMER_WITHOUT_CART);
    jdbcTemplate.update("DELETE FROM carts WHERE customer_id = ?", CUSTOMER_WITHOUT_CART);
    jdbcTemplate.update("UPDATE menu_items SET menu_item_stock = 50 WHERE menu_item_id = ?", KOFTA);
    jdbcTemplate.update(
        "UPDATE menu_items SET menu_item_stock = 75 WHERE menu_item_id = ?", FALAFEL);
    jdbcTemplate.update(
        "UPDATE menu_items SET menu_item_stock = 40 WHERE menu_item_id = ?", CLASSIC_BURGER);
    jdbcTemplate.update("UPDATE menu_items SET menu_item_stock = 30 WHERE menu_item_id = ?", WINGS);
    // Restaurants a test seeded, with their menus and items, follow by ON DELETE CASCADE.
    jdbcTemplate.update("DELETE FROM users WHERE user_email LIKE ?", EMAIL_PREFIX + "%");
  }

  /** {@link #client}, acting as the customer. */
  protected RestTestClient asCustomer(long customerId) {
    return jwts.asCustomer(client, customerId);
  }

  protected String addItemBody(long menuItemId, int quantity) {
    return """
        {"menu_item_id": %d, "quantity": %d}
        """
        .formatted(menuItemId, quantity);
  }

  /** Adds a line for the fixture customer as add-to-cart would, creating the cart if needed. */
  protected void addItem(long menuItemId, int quantity) {
    jdbcTemplate.update(
        """
        INSERT INTO carts (customer_id)
        SELECT ? WHERE NOT EXISTS (SELECT 1 FROM carts WHERE customer_id = ?)
        """,
        CUSTOMER_WITHOUT_CART,
        CUSTOMER_WITHOUT_CART);
    jdbcTemplate.update(
        """
        INSERT INTO cart_items (cart_id, menu_item_id, cart_item_quantity, cart_item_price)
        SELECT c.cart_id, m.menu_item_id, ?, m.menu_item_price
        FROM carts c, menu_items m WHERE c.customer_id = ? AND m.menu_item_id = ?
        """,
        quantity,
        CUSTOMER_WITHOUT_CART,
        menuItemId);
  }

  /** Empties the cart as clear-cart would, keeping the row. */
  protected void emptyCart(long cartId) {
    jdbcTemplate.update("DELETE FROM cart_items WHERE cart_id = ?", cartId);
  }

  protected int quantityOf(long cartItemId) {
    Integer quantity =
        jdbcTemplate.queryForObject(
            "SELECT cart_item_quantity FROM cart_items WHERE cart_item_id = ?",
            Integer.class,
            cartItemId);
    if (quantity == null) {
      throw new IllegalStateException("Cart item not found: " + cartItemId);
    }
    return quantity;
  }

  /**
   * Seeds a cart for {@link #CUSTOMER_WITHOUT_CART} holding one line, straight into the database,
   * so it can hold items add-to-cart would refuse. Returns the cart id.
   */
  protected long insertCartWithItem(long menuItemId, int quantity) {
    Long cartId =
        jdbcTemplate.queryForObject(
            "INSERT INTO carts (customer_id) VALUES (?) RETURNING cart_id",
            Long.class,
            CUSTOMER_WITHOUT_CART);
    if (cartId == null) {
      throw new IllegalStateException("Cart not created for customer " + CUSTOMER_WITHOUT_CART);
    }
    jdbcTemplate.update(
        """
        INSERT INTO cart_items (cart_id, menu_item_id, cart_item_quantity, cart_item_price)
        SELECT ?, menu_item_id, ?, menu_item_price FROM menu_items WHERE menu_item_id = ?
        """,
        cartId,
        quantity,
        menuItemId);
    return cartId;
  }

  protected void insertCartItem(long cartId, long menuItemId, int quantity) {
    jdbcTemplate.update(
        """
        INSERT INTO cart_items (cart_id, menu_item_id, cart_item_quantity, cart_item_price)
        SELECT ?, menu_item_id, ?, menu_item_price FROM menu_items WHERE menu_item_id = ?
        """,
        cartId,
        quantity,
        menuItemId);
  }

  protected long createCartWithItem(long menuItemId, int quantity) {
    addItem(menuItemId, quantity);
    return cartIdForCustomer(CUSTOMER_WITHOUT_CART);
  }

  protected long cartIdForCustomer(long customerId) {
    Long cartId =
        jdbcTemplate.queryForObject(
            "SELECT cart_id FROM carts WHERE customer_id = ?", Long.class, customerId);
    if (cartId == null) {
      throw new IllegalStateException("Cart not found for customer " + customerId);
    }
    return cartId;
  }

  protected long cartItemIdFor(long cartId) {
    Long cartItemId =
        jdbcTemplate.queryForObject(
            "SELECT cart_item_id FROM cart_items WHERE cart_id = ? ORDER BY cart_item_id LIMIT 1",
            Long.class,
            cartId);
    if (cartItemId == null) {
      throw new IllegalStateException("Cart item not found for cart " + cartId);
    }
    return cartItemId;
  }

  protected int stockFor(long menuItemId) {
    Integer stock =
        jdbcTemplate.queryForObject(
            "SELECT menu_item_stock FROM menu_items WHERE menu_item_id = ?",
            Integer.class,
            menuItemId);
    if (stock == null) {
      throw new IllegalStateException("Stock not found for menu item " + menuItemId);
    }
    return stock;
  }

  protected long cartItemIdFor(long cartId, long menuItemId) {
    Long cartItemId =
        jdbcTemplate.queryForObject(
            "SELECT cart_item_id FROM cart_items WHERE cart_id = ? AND menu_item_id = ?",
            Long.class,
            cartId,
            menuItemId);
    if (cartItemId == null) {
      throw new IllegalStateException("Cart item not found for menu item " + menuItemId);
    }
    return cartItemId;
  }

  protected boolean cartExists(long cartId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM carts WHERE cart_id = ?", Integer.class, cartId);
    return count != null && count > 0;
  }

  protected void setStock(long menuItemId, int stock) {
    jdbcTemplate.update(
        "UPDATE menu_items SET menu_item_stock = ? WHERE menu_item_id = ?", stock, menuItemId);
  }

  protected int cartItemCountFor(long cartId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM cart_items WHERE cart_id = ?", Integer.class, cartId);
    if (count == null) {
      throw new IllegalStateException("Cart item count not found for cart " + cartId);
    }
    return count;
  }
}
