package com.shopsphere.dto.payment;

import com.shopsphere.entity.PaymentMethod;
import com.shopsphere.payment.SimulatedOutcome;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Payment initiation. No card numbers or other instrument details are accepted: this is a
 * simulation. {@code simulateOutcome} lets clients and tests exercise both success and failure.
 */
public record PaymentRequest(
        @Schema(example = "1") @NotNull @Positive Long orderId,
        @Schema(example = "CARD") @NotNull PaymentMethod method,
        @Schema(example = "SUCCESS", description = "Simulated gateway result; defaults to SUCCESS")
        SimulatedOutcome simulateOutcome) {
}
