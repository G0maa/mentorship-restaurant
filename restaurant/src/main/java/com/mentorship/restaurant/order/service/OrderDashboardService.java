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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class OrderDashboardService {
  private final RestaurantService restaurantService;
  private final OrderRepository orderRepository;
  private final OrderRatingRepository orderRatingRepository;
  private final OrderDashboardMapper orderDashboardMapper;
  private final ZoneId zone;

  // Hand-written: Lombok drops @Value from generated parameters.
  public OrderDashboardService(
      RestaurantService restaurantService,
      OrderRepository orderRepository,
      OrderRatingRepository orderRatingRepository,
      OrderDashboardMapper orderDashboardMapper,
      @Value("${app.dashboard.zone}") ZoneId zone) {
    this.restaurantService = restaurantService;
    this.orderRepository = orderRepository;
    this.orderRatingRepository = orderRatingRepository;
    this.orderDashboardMapper = orderDashboardMapper;
    this.zone = zone;
  }

  /**
   * No {@code @Transactional}: an outer transaction would hold a connection idle while the three
   * queries each take their own, on other threads.
   */
  public OrderDashboardResponse viewDashboard(
      Long restaurantId, DashboardPeriod period, Long callerUserId) {
    restaurantService.ensureOwnedBy(restaurantId, callerUserId);
    OffsetDateTime from = period.startAt(ZonedDateTime.now(zone));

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
