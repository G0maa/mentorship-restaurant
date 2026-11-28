package com.mentorship.restaurant.order.model.request;

import java.time.DayOfWeek;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;

public enum DashboardPeriod {
  DAY,
  WEEK,
  MONTH,
  YEAR;

  /**
   * Midnight, in {@code now}'s zone, at the start of the calendar period containing {@code now}.
   */
  public OffsetDateTime startAt(ZonedDateTime now) {
    ZonedDateTime today = now.toLocalDate().atStartOfDay(now.getZone());
    ZonedDateTime start =
        switch (this) {
          case DAY -> today;
          case WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
          case MONTH -> today.withDayOfMonth(1);
          case YEAR -> today.withDayOfYear(1);
        };
    return start.toOffsetDateTime();
  }
}
