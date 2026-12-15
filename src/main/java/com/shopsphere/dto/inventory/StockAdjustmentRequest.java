package com.shopsphere.dto.inventory;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record StockAdjustmentRequest(
        @Schema(example = "25", description = "Positive to add stock, negative to remove it")
        @NotNull @Min(-1_000_000) @Max(1_000_000) Integer quantityChange,
        @Schema(example = "Restock from supplier PO-1042") @NotBlank @Size(max = 500) String reason) {
}
