package com.mentorship.restaurant.restaurant.repository;

import static com.mentorship.restaurant.support.RestaurantEndpointTestSupport.insertMenuItem;
import static com.mentorship.restaurant.support.RestaurantEndpointTestSupport.insertRestaurant;
import static com.mentorship.restaurant.support.RestaurantEndpointTestSupport.softDeleteRestaurant;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mentorship.restaurant.restaurant.model.entity.Menu;
import com.mentorship.restaurant.support.PostgresContainerConfig;
import java.time.OffsetDateTime;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@link MenuRepository}'s queries against the real schema, in a Testcontainers PostgreSQL. Each
 * test runs in a transaction rolled back at its end, so nothing it seeds outlives it. Pins the
 * constraint names {@code MenuService} maps to 409s, which its unit test can only mock.
 */
@DataJpaTest
@Import(PostgresContainerConfig.class)
class MenuRepositoryTest {

  @Autowired private MenuRepository menuRepository;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private RestaurantRepository restaurantRepository;

  @Test
  void findsTheRestaurantsMenu() {
    long restaurantId = newRestaurant();
    long menuId = menuIdOf(insertMenuItem(jdbcTemplate, restaurantId));

    assertThat(menuRepository.findActiveByRestaurantId(restaurantId))
        .get()
        .extracting(Menu::getId)
        .isEqualTo(menuId);
  }

  @Test
  void doesNotFindADeletedMenu() {
    long restaurantId = newRestaurant();
    long menuId = menuIdOf(insertMenuItem(jdbcTemplate, restaurantId));

    menuRepository.softDelete(menuId, OffsetDateTime.now());

    assertThat(menuRepository.findActiveByRestaurantId(restaurantId)).isEmpty();
    assertThat(menuRepository.existsByRestaurant_IdAndMenuDeletedAtIsNull(restaurantId)).isFalse();
  }

  @Test
  void doesNotFindTheMenuOfADeletedRestaurant() {
    long restaurantId = newRestaurant();
    insertMenuItem(jdbcTemplate, restaurantId);

    softDeleteRestaurant(jdbcTemplate, restaurantId);

    assertThat(menuRepository.findActiveByRestaurantId(restaurantId)).isEmpty();
  }

  @Test
  void aDeletedMenusCodeStaysTaken() {
    long restaurantId = newRestaurant();
    long menuId = menuIdOf(insertMenuItem(jdbcTemplate, restaurantId));

    menuRepository.softDelete(menuId, OffsetDateTime.now());

    assertThat(menuRepository.existsByMenuCode("TEST-MENU-" + restaurantId)).isTrue();
    assertThat(menuRepository.existsByMenuCodeAndIdNot("TEST-MENU-" + restaurantId, menuId))
        .isFalse();
  }

  @Test
  void aNewMenuIsAllowedOnceTheOldOneIsDeleted() {
    long restaurantId = newRestaurant();
    long menuId = menuIdOf(insertMenuItem(jdbcTemplate, restaurantId));
    menuRepository.softDelete(menuId, OffsetDateTime.now());

    menuRepository.saveAndFlush(menu(restaurantId, "NEW-MENU-" + restaurantId));

    assertThat(menuRepository.existsByRestaurant_IdAndMenuDeletedAtIsNull(restaurantId)).isTrue();
  }

  @Test
  void aSecondActiveMenuViolatesTheActiveMenuIndex() {
    long restaurantId = newRestaurant();
    insertMenuItem(jdbcTemplate, restaurantId);

    assertThatThrownBy(
            () -> menuRepository.saveAndFlush(menu(restaurantId, "SECOND-MENU-" + restaurantId)))
        .isInstanceOf(DataIntegrityViolationException.class)
        .satisfies(
            thrown -> assertThat(constraintName(thrown)).isEqualTo("uq_menus_active_restaurant"));
  }

  @Test
  void aTakenCodeViolatesTheMenuCodeConstraint() {
    long restaurantId = newRestaurant();
    insertMenuItem(jdbcTemplate, restaurantId);
    long otherId =
        insertRestaurant(
            jdbcTemplate, "Other Corner", "menu.repository.test.other@example.com", true);

    assertThatThrownBy(
            () -> menuRepository.saveAndFlush(menu(otherId, "TEST-MENU-" + restaurantId)))
        .isInstanceOf(DataIntegrityViolationException.class)
        .satisfies(thrown -> assertThat(constraintName(thrown)).isEqualTo("menus_menu_code_key"));
  }

  private Menu menu(long restaurantId, String code) {
    return Menu.builder()
        .restaurant(restaurantRepository.getReferenceById(restaurantId))
        .menuCode(code)
        .menuCategory("Main")
        .build();
  }

  private long newRestaurant() {
    return insertRestaurant(
        jdbcTemplate, "Koshary Corner", "menu.repository.test.koshary@example.com", true);
  }

  private long menuIdOf(long menuItemId) {
    return jdbcTemplate.queryForObject(
        "SELECT menu_id FROM menu_items WHERE menu_item_id = ?", Long.class, menuItemId);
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
