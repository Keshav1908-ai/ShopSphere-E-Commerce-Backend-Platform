package com.shopsphere.dto.product;

import com.shopsphere.entity.ProductStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.URL;

import java.math.BigDecimal;

/** Create-product payload (admin). Initial stock is recorded as an INITIAL_STOCK inventory transaction. */
public record ProductRequest(
        @Schema(example = "Aurora X2 Smartphone") @NotBlank @Size(max = 200) String name,
        @Schema(example = "6.7\" OLED, 256 GB storage") @Size(max = 5000) String description,
        @Schema(example = "ELEC-AUR-X2")
        @NotBlank @Size(max = 64)
        @Pattern(regexp = "^[A-Za-z0-9-_]+$", message = "may contain only letters, digits, '-' and '_'")
        String sku,
        @Schema(example = "649.00")
        @NotNull @DecimalMin("0.00") @DecimalMax("9999999999.99") @Digits(integer = 10, fraction = 2)
        BigDecimal price,
        @Schema(example = "1") @NotNull @Positive Long categoryId,
        @Schema(example = "50") @NotNull @Min(0) @Max(1_000_000) Integer stockQuantity,
        @Schema(example = "https://images.example.com/products/aurora-x2.jpg") @URL @Size(max = 500) String imageUrl,
        @Schema(example = "ACTIVE", description = "Defaults to ACTIVE") ProductStatus status) {
}
