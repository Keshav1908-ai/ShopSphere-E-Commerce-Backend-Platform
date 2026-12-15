package com.shopsphere.mapper;

import com.shopsphere.dto.review.ReviewResponse;
import com.shopsphere.entity.ProductReview;

public final class ReviewMapper {

    private ReviewMapper() {
    }

    /** Reviewer is shown as "First L." so that customers' full names are not published. */
    public static ReviewResponse toResponse(ProductReview review) {
        var user = review.getUser();
        String displayName = user.getFirstName() + " "
                + (user.getLastName().isEmpty() ? "" : user.getLastName().charAt(0) + ".");
        return new ReviewResponse(
                review.getId(),
                review.getProduct().getId(),
                user.getId(),
                displayName.trim(),
                review.getRating(),
                review.getTitle(),
                review.getComment(),
                review.getCreatedAt(),
                review.getUpdatedAt());
    }
}
