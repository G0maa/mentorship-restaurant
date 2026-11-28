package com.mentorship.restaurant.order.repository;

import com.mentorship.restaurant.order.model.entity.OrderRating;
import java.time.OffsetDateTime;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface OrderRatingRepository extends JpaRepository<OrderRating, Long> {

  /** Filters on the order's creation time, not the rating's own. */
  @Transactional(readOnly = true)
  @Query(
      """
      select avg(r.score) as average, count(r) as count
      from OrderRating r join r.order o
      where o.restaurant.id = :restaurantId and o.createdAt >= :from
      """)
  RatingSummaryProjection summarizeForRestaurantSince(
      @Param("restaurantId") Long restaurantId, @Param("from") OffsetDateTime from);
}
