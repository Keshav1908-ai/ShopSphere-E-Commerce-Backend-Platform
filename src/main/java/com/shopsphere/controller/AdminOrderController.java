package com.shopsphere.controller;

import com.shopsphere.config.OpenApiConfig;
import com.shopsphere.dto.common.ApiResponse;
import com.shopsphere.dto.order.OrderResponse;
import com.shopsphere.dto.order.UpdateOrderStatusRequest;
import com.shopsphere.security.AuthenticatedUser;
import com.shopsphere.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/orders")
@Tag(name = "Admin - Orders")
@SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
public class AdminOrderController {

    private final OrderService orderService;

    public AdminOrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PutMapping("/{orderId}/status")
    @Operation(summary = "Advance or cancel an order",
            description = "Transitions: PENDING→CONFIRMED (paid only)|CANCELLED, CONFIRMED→PROCESSING|CANCELLED, "
                    + "PROCESSING→SHIPPED|CANCELLED, SHIPPED→DELIVERED. Invalid transitions return 409.")
    public ApiResponse<OrderResponse> updateStatus(@PathVariable Long orderId,
                                                   @Valid @RequestBody UpdateOrderStatusRequest request,
                                                   @AuthenticationPrincipal AuthenticatedUser admin) {
        return ApiResponse.ok("Order status updated",
                orderService.updateStatus(orderId, request.status(), request.reason(), admin.id()));
    }
}
