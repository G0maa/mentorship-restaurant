package com.mentorship.restaurant.order.model.response;

import com.mentorship.restaurant.order.model.entity.OrderStatus;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderDashboardResponse {
  private Long restaurantId;
  private String period;
  private OffsetDateTime periodStart;
  private Map<OrderStatus, Long> ordersByStatus;
  private long orderCount;
  private BigDecimal revenue;
  private Double averageRating;
  private long ratingCount;
}
