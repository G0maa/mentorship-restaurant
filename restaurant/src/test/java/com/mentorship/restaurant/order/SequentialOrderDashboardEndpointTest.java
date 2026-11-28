package com.mentorship.restaurant.order;

import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "app.dashboard.parallel=false")
class SequentialOrderDashboardEndpointTest extends OrderDashboardEndpointTest {

  @Override
  protected String emailPrefix() {
    return "dashboard-seq.";
  }
}
