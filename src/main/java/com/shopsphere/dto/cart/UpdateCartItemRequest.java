package com.shopsphere.dto.cart;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record UpdateCartItemRequest(@Schema(example = "3") @NotNull @Min(1) @Max(1000) Integer quantity) {
}
