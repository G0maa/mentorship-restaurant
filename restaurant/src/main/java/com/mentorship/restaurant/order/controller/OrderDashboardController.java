package com.mentorship.restaurant.order.controller;

import com.mentorship.restaurant.order.model.request.DashboardPeriod;
import com.mentorship.restaurant.order.model.response.OrderDashboardResponse;
import com.mentorship.restaurant.order.service.OrderDashboardService;
import com.mentorship.restaurant.user.model.Caller;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/orders")
@Tag(name = "Order dashboard")
@RequiredArgsConstructor
public class OrderDashboardController {
  private final OrderDashboardService orderDashboardService;

  @PreAuthorize("hasAuthority('order.read')")
  @GetMapping("/dashboard")
  public ResponseEntity<OrderDashboardResponse> viewDashboard(
      @AuthenticationPrincipal Caller caller,
      @RequestParam Long restaurantId,
      @RequestParam(defaultValue = "day") DashboardPeriod period) {
    return ResponseEntity.ok(
        orderDashboardService.viewDashboard(restaurantId, period, caller.userId()));
  }
}
