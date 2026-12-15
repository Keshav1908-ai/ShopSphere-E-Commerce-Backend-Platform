package com.shopsphere.controller;

import com.shopsphere.config.OpenApiConfig;
import com.shopsphere.dto.common.ApiResponse;
import com.shopsphere.dto.common.PageResponse;
import com.shopsphere.dto.order.CancelOrderRequest;
import com.shopsphere.dto.order.OrderResponse;
import com.shopsphere.dto.order.OrderSummaryResponse;
import com.shopsphere.dto.order.PlaceOrderRequest;
import com.shopsphere.entity.OrderStatus;
import com.shopsphere.security.AuthenticatedUser;
import com.shopsphere.service.OrderService;
import com.shopsphere.util.PageRequests;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
@Tag(name = "Orders")
@SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    @Operation(summary = "Place an order from the cart",
            description = "Atomically locks stock, creates the order (status PENDING) and empties the cart.")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Order placed"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Insufficient stock"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Empty cart or unavailable product")})
    public ResponseEntity<ApiResponse<OrderResponse>> placeOrder(@AuthenticationPrincipal AuthenticatedUser user,
                                                                 @Valid @RequestBody PlaceOrderRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Order placed successfully", orderService.placeOrder(user.id(), request)));
    }

    @GetMapping
    @Operation(summary = "List orders",
            description = "Customers get their own orders; administrators get all orders. Optional status filter.")
    public ApiResponse<PageResponse<OrderSummaryResponse>> list(@AuthenticationPrincipal AuthenticatedUser user,
                                                                @RequestParam(required = false) OrderStatus status,
                                                                @RequestParam(defaultValue = "0") @Min(0) int page,
                                                                @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        Pageable pageable = newestFirst(page, size);
        PageResponse<OrderSummaryResponse> result = user.isAdmin()
                ? orderService.getAllOrders(status, pageable)
                : orderService.getUserOrders(user.id(), status, pageable);
        return ApiResponse.ok("Orders retrieved successfully", result);
    }

    @GetMapping("/history")
    @Operation(summary = "The signed-in user's own order history, newest first")
    public ApiResponse<PageResponse<OrderSummaryResponse>> history(@AuthenticationPrincipal AuthenticatedUser user,
                                                                   @RequestParam(required = false) OrderStatus status,
                                                                   @RequestParam(defaultValue = "0") @Min(0) int page,
                                                                   @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.ok("Order history retrieved successfully",
                orderService.getUserOrders(user.id(), status, newestFirst(page, size)));
    }

    @GetMapping("/{orderId}")
    @Operation(summary = "Get order details", description = "Customers can only read their own orders (404 otherwise).")
    public ApiResponse<OrderResponse> get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long orderId) {
        return ApiResponse.ok("Order retrieved successfully", orderService.getOrder(orderId, user.id(), user.isAdmin()));
    }

    @PutMapping("/{orderId}/cancel")
    @Operation(summary = "Cancel an order",
            description = "Allowed while PENDING or CONFIRMED. Restores stock and refunds a successful payment.")
    public ApiResponse<OrderResponse> cancel(@AuthenticationPrincipal AuthenticatedUser user,
                                             @PathVariable Long orderId,
                                             @Valid @RequestBody(required = false) CancelOrderRequest request) {
        return ApiResponse.ok("Order cancelled successfully",
                orderService.cancelByCustomer(orderId, user.id(), request == null ? null : request.reason()));
    }

    private static Pageable newestFirst(int page, int size) {
        return PageRequests.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
    }
}
