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
import java.util.concurrent.Executor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class OrderDashboardService {
  private final RestaurantService restaurantService;
  private final OrderRepository orderRepository;
  private final OrderRatingRepository orderRatingRepository;
  private final OrderDashboardMapper orderDashboardMapper;
  private final Executor dashboardExecutor;
  private final ZoneId zone;
  private final boolean parallel;

  // Hand-written: Lombok drops @Qualifier from generated parameters, and Boot defines its own
  // application task executor too.
  public OrderDashboardService(
      RestaurantService restaurantService,
      OrderRepository orderRepository,
      OrderRatingRepository orderRatingRepository,
      OrderDashboardMapper orderDashboardMapper,
      @Qualifier("dashboardExecutor") Executor dashboardExecutor,
      @Value("${app.dashboard.zone}") ZoneId zone,
      @Value("${app.dashboard.parallel}") boolean parallel) {
    this.restaurantService = restaurantService;
    this.orderRepository = orderRepository;
    this.orderRatingRepository = orderRatingRepository;
    this.orderDashboardMapper = orderDashboardMapper;
    this.dashboardExecutor = dashboardExecutor;
    this.zone = zone;
    this.parallel = parallel;
  }

  /**
   * No {@code @Transactional}: an outer transaction would hold a connection idle while the three
   * queries each take their own, on other threads.
   */
  public OrderDashboardResponse viewDashboard(
      Long restaurantId, DashboardPeriod period, Long callerUserId) {
    restaurantService.ensureOwnedBy(restaurantId, callerUserId);
    OffsetDateTime from = period.startAt(ZonedDateTime.now(zone));

    List<OrderStatusCountProjection> counts;
    BigDecimal revenue;
    RatingSummaryProjection ratings;
    if (parallel) {
      CompletableFuture<List<OrderStatusCountProjection>> countsFuture =
          CompletableFuture.supplyAsync(
              () -> orderRepository.countByStatusForRestaurantSince(restaurantId, from),
              dashboardExecutor);
      CompletableFuture<BigDecimal> revenueFuture =
          CompletableFuture.supplyAsync(
              () ->
                  orderRepository.sumTotalForRestaurantSince(
                      restaurantId, OrderStatus.DELIVERED, from),
              dashboardExecutor);
      CompletableFuture<RatingSummaryProjection> ratingsFuture =
          CompletableFuture.supplyAsync(
              () -> orderRatingRepository.summarizeForRestaurantSince(restaurantId, from),
              dashboardExecutor);
      counts = countsFuture.join();
      revenue = revenueFuture.join();
      ratings = ratingsFuture.join();
    } else {
      counts = orderRepository.countByStatusForRestaurantSince(restaurantId, from);
      revenue =
          orderRepository.sumTotalForRestaurantSince(restaurantId, OrderStatus.DELIVERED, from);
      ratings = orderRatingRepository.summarizeForRestaurantSince(restaurantId, from);
    }
    return orderDashboardMapper.toResponse(restaurantId, period, from, counts, revenue, ratings);
  }
}
