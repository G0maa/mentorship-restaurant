package com.mentorship.restaurant.order.service;

import com.mentorship.restaurant.order.model.entity.OrderStatus;
import com.mentorship.restaurant.order.model.mapper.OrderDashboardMapper;
import com.mentorship.restaurant.order.model.request.DashboardPeriod;
import com.mentorship.restaurant.order.model.response.OrderDashboardResponse;
import com.mentorship.restaurant.order.repository.OrderRatingRepository;
import com.mentorship.restaurant.order.repository.OrderRepository;
import com.mentorship.restaurant.order.repository.OrderStatusCountProjection;
import com.mentorship.restaurant.order.repository.RatingSummaryProjection;
import com.mentorship.restaurant.restaurant.service.RestaurantService;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class OrderDashboardService {
  // Every restaurant is in Cairo, so its day starts at Cairo's midnight.
  private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");

  private final RestaurantService restaurantService;
  private final OrderRepository orderRepository;
  private final OrderRatingRepository orderRatingRepository;
  private final OrderDashboardMapper orderDashboardMapper;

  /**
   * No {@code @Transactional}: an outer transaction would hold a connection idle while the three
   * queries each take their own, on other threads.
   */
  public OrderDashboardResponse viewDashboard(
      Long restaurantId, DashboardPeriod period, Long callerUserId) {
    restaurantService.ensureOwnedBy(restaurantId, callerUserId);
    OffsetDateTime from = period.startAt(ZonedDateTime.now(CAIRO));

    CompletableFuture<List<OrderStatusCountProjection>> counts =
        CompletableFuture.supplyAsync(
            () -> orderRepository.countByStatusForRestaurantSince(restaurantId, from));
    CompletableFuture<BigDecimal> revenue =
        CompletableFuture.supplyAsync(
            () ->
                orderRepository.sumTotalForRestaurantSince(
                    restaurantId, OrderStatus.DELIVERED, from));
    CompletableFuture<RatingSummaryProjection> ratings =
        CompletableFuture.supplyAsync(
            () -> orderRatingRepository.summarizeForRestaurantSince(restaurantId, from));

    return orderDashboardMapper.toResponse(
        restaurantId, period, from, counts.join(), revenue.join(), ratings.join());
  }
}
