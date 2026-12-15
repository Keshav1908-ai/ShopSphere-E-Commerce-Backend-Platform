package com.shopsphere.controller;

import com.shopsphere.config.OpenApiConfig;
import com.shopsphere.dto.common.ApiResponse;
import com.shopsphere.dto.payment.PaymentRequest;
import com.shopsphere.dto.payment.PaymentResponse;
import com.shopsphere.entity.PaymentStatus;
import com.shopsphere.payment.PaymentService;
import com.shopsphere.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/payments")
@Tag(name = "Payments")
@SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping
    @Operation(summary = "Pay for a PENDING order (simulated)",
            description = "Set simulateOutcome=FAILURE to simulate a declined payment. A successful payment moves the "
                    + "order to CONFIRMED. Send an Idempotency-Key header to make retries safe.")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Payment processed (SUCCESS)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Payment declined (FAILED) or idempotent replay"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Order already paid / payment in progress / not payable")})
    public ResponseEntity<ApiResponse<PaymentResponse>> pay(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody PaymentRequest request,
            @Parameter(description = "Client-generated unique key for safe retries")
            @RequestHeader(name = "Idempotency-Key", required = false) @Size(max = 100) String idempotencyKey) {
        PaymentResponse payment = paymentService.pay(user.id(), request, idempotencyKey);
        boolean success = payment.status() == PaymentStatus.SUCCESS;
        return ResponseEntity.status(success ? HttpStatus.CREATED : HttpStatus.OK)
                .body(ApiResponse.ok(success ? "Payment successful" : "Payment " + payment.status().name().toLowerCase(),
                        payment));
    }

    @GetMapping("/{paymentId}")
    @Operation(summary = "Get a payment")
    public ApiResponse<PaymentResponse> get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long paymentId) {
        return ApiResponse.ok("Payment retrieved successfully",
                paymentService.getPayment(paymentId, user.id(), user.isAdmin()));
    }

    @GetMapping("/order/{orderId}")
    @Operation(summary = "All payment attempts for an order, newest first")
    public ApiResponse<List<PaymentResponse>> forOrder(@AuthenticationPrincipal AuthenticatedUser user,
                                                       @PathVariable Long orderId) {
        return ApiResponse.ok("Payments retrieved successfully",
                paymentService.getPaymentsForOrder(orderId, user.id(), user.isAdmin()));
    }
}
