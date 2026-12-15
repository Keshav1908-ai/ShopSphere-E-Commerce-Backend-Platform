package com.shopsphere.dto.review;

import java.time.Instant;

public record ReviewResponse(
        Long id,
        Long productId,
        Long userId,
        String reviewerName,
        int rating,
        String title,
        String comment,
        Instant createdAt,
        Instant updatedAt) {
}
