package com.mentorship.restaurant.cart;

import static org.assertj.core.api.Assertions.assertThat;

import com.mentorship.restaurant.support.CartEndpointTestSupport;
import com.mentorship.restaurant.support.QueryCounter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ViewCartEndpointTest extends CartEndpointTestSupport {

  private static final long EXPECTED_STATEMENTS = 3;

  @Autowired QueryCounter queries;

  @Test
  void viewsACart() {
    long cartId = createCartWithItem(KOFTA, 2);

    asCustomer(CUSTOMER_WITHOUT_CART)
        .get()
        .uri("/api/v1/cart/{cartId}", cartId)
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.id")
        .isEqualTo(cartId)
        .jsonPath("$.customer_id")
        .isEqualTo(CUSTOMER_WITHOUT_CART)
        .jsonPath("$.items.length()")
        .isEqualTo(1)
        .jsonPath("$.items[0].item_name")
        .isEqualTo("Kofta Platter")
        .jsonPath("$.items[0].quantity")
        .isEqualTo(2)
        .jsonPath("$.total")
        .isEqualTo(370.00);
  }

  @Test
  void viewsACartWhoseQuantityExceedsCurrentStock() {
    long cartId = createCartWithItem(KOFTA, 40);
    setStock(KOFTA, 1);

    asCustomer(CUSTOMER_WITHOUT_CART)
        .get()
        .uri("/api/v1/cart/{cartId}", cartId)
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.items[0].quantity")
        .isEqualTo(40);
  }

  @Test
  void viewsAnEmptyCart() {
    long cartId = createCartWithItem(KOFTA, 2);
    emptyCart(cartId);

    asCustomer(CUSTOMER_WITHOUT_CART)
        .get()
        .uri("/api/v1/cart/{cartId}", cartId)
        .exchange()
        .expectStatus()
        .isOk()
        .expectBody()
        .jsonPath("$.items.length()")
        .isEqualTo(0)
        .jsonPath("$.total")
        .isEqualTo(0);
  }

  @Test
  void rejectsAnUnknownCart() {
    asCustomer(CUSTOMER_WITHOUT_CART)
        .get()
        .uri("/api/v1/cart/{cartId}", 999999L)
        .exchange()
        .expectStatus()
        .isNotFound()
        .expectBody()
        .jsonPath("$.message")
        .isEqualTo("Cart not found");
  }

  @Test
  void rejectsAnotherCustomersCart() {
    long cartId = createCartWithItem(KOFTA, 1);

    // Scoped to the caller, someone else's cart is not found (#83 part 2).
    asCustomer(1L)
        .get()
        .uri("/api/v1/cart/{cartId}", cartId)
        .exchange()
        .expectStatus()
        .isNotFound();
  }

  @Test
  void runsTheSameQueriesForThreeLinesAsForOne() {
    long cartId = insertCartWithItem(KOFTA, 1);
    long one = statementsForViewing(cartId, 1);

    insertCartItem(cartId, FALAFEL, 1);
    insertCartItem(cartId, 3L, 1);
    long many = statementsForViewing(cartId, 3);

    assertThat(many).isEqualTo(one);
    assertThat(one).isEqualTo(EXPECTED_STATEMENTS);
  }

  private long statementsForViewing(long cartId, int lines) {
    return queries.statementsDuring(
        () ->
            asCustomer(CUSTOMER_WITHOUT_CART)
                .get()
                .uri("/api/v1/cart/{cartId}", cartId)
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody()
                .jsonPath("$.items.length()")
                .isEqualTo(lines));
  }
}
