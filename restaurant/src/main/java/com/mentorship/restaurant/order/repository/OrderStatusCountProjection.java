package com.mentorship.restaurant.order.repository;

import com.mentorship.restaurant.order.model.entity.OrderStatus;

public interface OrderStatusCountProjection {
  OrderStatus getStatus();

  long getCount();
}
