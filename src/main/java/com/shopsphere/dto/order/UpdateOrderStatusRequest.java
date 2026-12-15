package com.shopsphere.dto.order;

import com.shopsphere.entity.OrderStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateOrderStatusRequest(
        @Schema(example = "SHIPPED") @NotNull OrderStatus status,
        @Schema(description = "Required context when cancelling", example = "Customer requested by phone")
        @Size(max = 500) String reason) {
}
