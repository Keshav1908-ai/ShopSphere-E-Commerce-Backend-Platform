package com.shopsphere.dto.review;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ReviewRequest(
        @Schema(example = "5") @NotNull @Min(1) @Max(5) Integer rating,
        @Schema(example = "Excellent value") @Size(max = 150) String title,
        @Schema(example = "Battery easily lasts two days.") @Size(max = 5000) String comment) {
}
