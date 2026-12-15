package com.shopsphere.dto.order;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PlaceOrderRequest(
        @Schema(example = "221B Baker Street, London NW1 6XE, UK")
        @NotBlank @Size(min = 10, max = 500) String shippingAddress) {
}
