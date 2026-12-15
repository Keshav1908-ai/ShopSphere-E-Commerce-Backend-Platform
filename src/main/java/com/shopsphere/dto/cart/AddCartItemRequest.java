package com.shopsphere.dto.cart;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record AddCartItemRequest(
        @Schema(example = "1") @NotNull @Positive Long productId,
        @Schema(example = "2") @NotNull @Min(1) @Max(1000) Integer quantity) {
}
