package com.shopsphere.dto.product;

import com.shopsphere.entity.ProductStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.URL;

import java.math.BigDecimal;

/**
 * Update-product payload (admin). Stock is intentionally absent: stock changes must go through
 * the inventory adjustment endpoint so that every movement is audited and locked correctly.
 */
public record ProductUpdateRequest(
        @Schema(example = "Aurora X2 Smartphone (2026)") @NotBlank @Size(max = 200) String name,
        @Size(max = 5000) String description,
        @Schema(example = "ELEC-AUR-X2")
        @NotBlank @Size(max = 64)
        @Pattern(regexp = "^[A-Za-z0-9-_]+$", message = "may contain only letters, digits, '-' and '_'")
        String sku,
        @Schema(example = "599.00")
        @NotNull @DecimalMin("0.00") @DecimalMax("9999999999.99") @Digits(integer = 10, fraction = 2)
        BigDecimal price,
        @Schema(example = "1") @NotNull @Positive Long categoryId,
        @URL @Size(max = 500) String imageUrl,
        @Schema(example = "ACTIVE") @NotNull ProductStatus status) {
}
