package com.shopsphere.controller;

import com.shopsphere.config.OpenApiConfig;
import com.shopsphere.dto.common.ApiResponse;
import com.shopsphere.dto.common.PageResponse;
import com.shopsphere.dto.review.ReviewRequest;
import com.shopsphere.dto.review.ReviewResponse;
import com.shopsphere.security.AuthenticatedUser;
import com.shopsphere.service.ReviewService;
import com.shopsphere.util.PageRequests;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Reviews")
public class ReviewController {

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping("/api/products/{productId}/reviews")
    @Operation(summary = "List reviews of a product, newest first")
    public ApiResponse<PageResponse<ReviewResponse>> list(@PathVariable Long productId,
                                                          @RequestParam(defaultValue = "0") @Min(0) int page,
                                                          @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        var pageable = PageRequests.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        return ApiResponse.ok("Reviews retrieved successfully", reviewService.getProductReviews(productId, pageable));
    }

    @PostMapping("/api/products/{productId}/reviews")
    @SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
    @Operation(summary = "Review a product",
            description = "Requires a DELIVERED order containing the product (422 otherwise); one review per product (409).")
    public ResponseEntity<ApiResponse<ReviewResponse>> create(@PathVariable Long productId,
                                                              @Valid @RequestBody ReviewRequest request,
                                                              @AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Review submitted successfully", reviewService.create(productId, user.id(), request)));
    }

    @PutMapping("/api/reviews/{reviewId}")
    @SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
    @Operation(summary = "Update your review")
    public ApiResponse<ReviewResponse> update(@PathVariable Long reviewId, @Valid @RequestBody ReviewRequest request,
                                              @AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok("Review updated successfully", reviewService.update(reviewId, user.id(), request));
    }

    @DeleteMapping("/api/reviews/{reviewId}")
    @SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
    @Operation(summary = "Delete a review (author or admin)")
    public ApiResponse<Void> delete(@PathVariable Long reviewId, @AuthenticationPrincipal AuthenticatedUser user) {
        reviewService.delete(reviewId, user.id(), user.isAdmin());
        return ApiResponse.ok("Review deleted successfully");
    }
}
