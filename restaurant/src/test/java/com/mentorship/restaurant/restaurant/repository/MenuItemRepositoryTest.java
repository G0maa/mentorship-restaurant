package com.mentorship.restaurant.restaurant.repository;

import static com.mentorship.restaurant.support.RestaurantEndpointTestSupport.insertMenuItem;
import static com.mentorship.restaurant.support.RestaurantEndpointTestSupport.insertRestaurant;
import static com.mentorship.restaurant.support.RestaurantEndpointTestSupport.softDeleteMenuItem;
import static com.mentorship.restaurant.support.RestaurantEndpointTestSupport.softDeleteRestaurant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mentorship.restaurant.restaurant.model.entity.MenuItem;
import com.mentorship.restaurant.support.PostgresContainerConfig;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@link MenuItemRepository}'s queries against the real schema, in a Testcontainers PostgreSQL: the
 * soft-delete filters every lookup shares and the conditional stock decrement checkout and
 * create-order rely on. Each test is rolled back at its end.
 */
@DataJpaTest
@Import(PostgresContainerConfig.class)
class MenuItemRepositoryTest {

  @Autowired private MenuItemRepository menuItemRepository;
  @Autowired private MenuRepository menuRepository;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  void findsAnActiveItem() {
    long itemId = insertMenuItem(jdbcTemplate, newRestaurant("koshary"));

    assertThat(menuItemRepository.findActiveById(itemId)).isPresent();
  }

  @Test
  void doesNotFindADeletedItem() {
    long itemId = insertMenuItem(jdbcTemplate, newRestaurant("koshary"));

    softDeleteMenuItem(jdbcTemplate, itemId);

    assertThat(menuItemRepository.findActiveById(itemId)).isEmpty();
  }

  @Test
  void doesNotFindAnItemOfADeletedMenu() {
    long itemId = insertMenuItem(jdbcTemplate, newRestaurant("koshary"));

    menuRepository.softDelete(menuIdOf(itemId), OffsetDateTime.now());

    assertThat(menuItemRepository.findActiveById(itemId)).isEmpty();
  }

  @Test
  void doesNotFindAnItemOfADeletedRestaurant() {
    long restaurantId = newRestaurant("koshary");
    long itemId = insertMenuItem(jdbcTemplate, restaurantId);

    softDeleteRestaurant(jdbcTemplate, restaurantId);

    assertThat(menuItemRepository.findActiveById(itemId)).isEmpty();
  }

  @Test
  void findsOnlyTheActiveItemsOfSeveral() {
    long activeId = insertMenuItem(jdbcTemplate, newRestaurant("koshary"));
    long deletedId = insertMenuItem(jdbcTemplate, newRestaurant("other"));
    softDeleteMenuItem(jdbcTemplate, deletedId);

    assertThat(menuItemRepository.findActiveByIdIn(List.of(activeId, deletedId)))
        .extracting(MenuItem::getId)
        .containsExactly(activeId);
  }

  @Test
  void softDeletesEveryItemOfTheMenuAndNoOther() {
    long itemId = insertMenuItem(jdbcTemplate, newRestaurant("koshary"));
    long secondId = insertItemOnMenu(menuIdOf(itemId), "SECOND-ITEM-" + itemId);
    long otherId = insertMenuItem(jdbcTemplate, newRestaurant("other"));

    menuItemRepository.softDeleteAllOfMenu(menuIdOf(itemId), OffsetDateTime.now());

    assertThat(isDeleted(itemId)).isTrue();
    assertThat(isDeleted(secondId)).isTrue();
    assertThat(isDeleted(otherId)).isFalse();
  }

  @Test
  void decrementsStockThatCoversTheQuantity() {
    long itemId = insertMenuItem(jdbcTemplate, newRestaurant("koshary"));

    assertThat(menuItemRepository.decrementStockIfAvailable(itemId, 50)).isEqualTo(1);

    assertThat(stockOf(itemId)).isZero();
  }

  @Test
  void leavesStockAloneWhenItDoesNotCoverTheQuantity() {
    long itemId = insertMenuItem(jdbcTemplate, newRestaurant("koshary"));

    assertThat(menuItemRepository.decrementStockIfAvailable(itemId, 51)).isZero();

    assertThat(stockOf(itemId)).isEqualTo(50);
  }

  @Test
  void incrementsStock() {
    long itemId = insertMenuItem(jdbcTemplate, newRestaurant("koshary"));

    assertThat(menuItemRepository.incrementStock(itemId, 5)).isEqualTo(1);

    assertThat(stockOf(itemId)).isEqualTo(55);
  }

  @Test
  void aTakenCodeViolatesTheItemCodeConstraint() {
    long itemId = insertMenuItem(jdbcTemplate, newRestaurant("koshary"));
    MenuItem item =
        MenuItem.builder()
            .menu(menuRepository.getReferenceById(menuIdOf(itemId)))
            .menuItemCode(codeOf(itemId))
            .name("Second Dish")
            .itemPrice(new BigDecimal("10.00"))
            .stock(5)
            .isAvailable(true)
            .build();

    assertThatThrownBy(() -> menuItemRepository.saveAndFlush(item))
        .isInstanceOf(DataIntegrityViolationException.class)
        .satisfies(
            thrown ->
                assertThat(constraintName(thrown)).isEqualTo("menu_items_menu_item_code_key"));
  }

  private long newRestaurant(String name) {
    return insertRestaurant(
        jdbcTemplate, name, "menu.item.repository.test." + name + "@example.com", true);
  }

  private long insertItemOnMenu(long menuId, String code) {
    return jdbcTemplate.queryForObject(
        """
        INSERT INTO menu_items
          (menu_id, menu_item_code, menu_item_name, menu_item_price, menu_item_stock)
        VALUES (?, ?, 'Second Dish', 10.00, 5)
        RETURNING menu_item_id
        """,
        Long.class,
        menuId,
        code);
  }

  private long menuIdOf(long itemId) {
    return jdbcTemplate.queryForObject(
        "SELECT menu_id FROM menu_items WHERE menu_item_id = ?", Long.class, itemId);
  }

  private String codeOf(long itemId) {
    return jdbcTemplate.queryForObject(
        "SELECT menu_item_code FROM menu_items WHERE menu_item_id = ?", String.class, itemId);
  }

  private int stockOf(long itemId) {
    return jdbcTemplate.queryForObject(
        "SELECT menu_item_stock FROM menu_items WHERE menu_item_id = ?", Integer.class, itemId);
  }

  private boolean isDeleted(long itemId) {
    return Boolean.TRUE.equals(
        jdbcTemplate.queryForObject(
            "SELECT menu_item_deleted_at IS NOT NULL FROM menu_items WHERE menu_item_id = ?",
            Boolean.class,
            itemId));
  }

  private static String constraintName(Throwable thrown) {
    for (Throwable cause = thrown; cause != null; cause = cause.getCause()) {
      if (cause instanceof ConstraintViolationException violation) {
        return violation.getConstraintName();
      }
    }
    return null;
  }
}
