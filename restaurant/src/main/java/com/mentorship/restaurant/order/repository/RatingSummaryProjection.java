package com.mentorship.restaurant.order.repository;

public interface RatingSummaryProjection {
  Double getAverage();

  long getCount();
}
