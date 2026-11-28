package com.mentorship.restaurant.order.model.mapper;

import com.mentorship.restaurant.order.model.entity.OrderStatus;
import com.mentorship.restaurant.order.model.request.DashboardPeriod;
import com.mentorship.restaurant.order.model.response.OrderDashboardResponse;
import com.mentorship.restaurant.order.repository.OrderStatusCountProjection;
import com.mentorship.restaurant.order.repository.RatingSummaryProjection;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class OrderDashboardMapper {

  public OrderDashboardResponse toResponse(
      Long restaurantId,
      DashboardPeriod period,
      OffsetDateTime periodStart,
      List<OrderStatusCountProjection> counts,
      BigDecimal revenue,
      RatingSummaryProjection ratings) {
    Map<OrderStatus, Long> byStatus = new EnumMap<>(OrderStatus.class);
    for (OrderStatus status : OrderStatus.values()) {
      byStatus.put(status, 0L);
    }
    counts.forEach(count -> byStatus.put(count.getStatus(), count.getCount()));
    long orderCount = byStatus.values().stream().mapToLong(Long::longValue).sum();

    return new OrderDashboardResponse(
        restaurantId,
        period.name().toLowerCase(Locale.ROOT),
        periodStart,
        byStatus,
        orderCount,
        revenue == null ? BigDecimal.ZERO : revenue,
        ratings.getAverage(),
        ratings.getCount());
  }
}
