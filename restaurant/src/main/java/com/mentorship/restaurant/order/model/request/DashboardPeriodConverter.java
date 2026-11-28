package com.mentorship.restaurant.order.model.request;

import java.util.Locale;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

@Component
public class DashboardPeriodConverter implements Converter<String, DashboardPeriod> {
  @Override
  public DashboardPeriod convert(String source) {
    return DashboardPeriod.valueOf(source.trim().toUpperCase(Locale.ROOT));
  }
}
