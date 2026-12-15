package com.shopsphere.mapper;

import com.shopsphere.dto.product.ProductResponse;
import com.shopsphere.entity.Product;

public final class ProductMapper {

    private ProductMapper() {
    }

    /** Expects {@code product.category} to be initialised (fetched via entity graph or join fetch). */
    public static ProductResponse toResponse(Product p) {
        return new ProductResponse(
                p.getId(),
                p.getName(),
                p.getDescription(),
                p.getSku(),
                p.getPrice(),
                p.getCategory().getId(),
                p.getCategory().getName(),
                p.getStockQuantity(),
                p.isActive() && p.getStockQuantity() > 0,
                p.getImageUrl(),
                p.getStatus(),
                p.getAverageRating(),
                p.getReviewCount(),
                p.getSoldCount(),
                p.getCreatedAt(),
                p.getUpdatedAt());
    }
}
