package com.shopsphere.dto.product;

import com.shopsphere.entity.ProductStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record ProductResponse(
        Long id,
        String name,
        String description,
        String sku,
        BigDecimal price,
        Long categoryId,
        String categoryName,
        int stockQuantity,
        boolean inStock,
        String imageUrl,
        ProductStatus status,
        BigDecimal averageRating,
        int reviewCount,
        int soldCount,
        Instant createdAt,
        Instant updatedAt) {
}
