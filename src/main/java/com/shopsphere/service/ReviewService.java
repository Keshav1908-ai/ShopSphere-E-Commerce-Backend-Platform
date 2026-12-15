package com.shopsphere.service;

import com.shopsphere.cache.CatalogCacheEvictor;
import com.shopsphere.dto.common.PageResponse;
import com.shopsphere.dto.review.ReviewRequest;
import com.shopsphere.dto.review.ReviewResponse;
import com.shopsphere.entity.OrderStatus;
import com.shopsphere.entity.Product;
import com.shopsphere.entity.ProductReview;
import com.shopsphere.exception.BusinessRuleException;
import com.shopsphere.exception.DuplicateResourceException;
import com.shopsphere.exception.ResourceNotFoundException;
import com.shopsphere.mapper.ReviewMapper;
import com.shopsphere.repository.OrderItemRepository;
import com.shopsphere.repository.ProductRepository;
import com.shopsphere.repository.ProductReviewRepository;
import com.shopsphere.repository.UserRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Reviews and ratings. Only customers with a DELIVERED order containing the product may review
 * it, once per product. The product's average rating and review count are denormalised onto the
 * product row (recomputed in one SQL statement after every change) so that listings can sort and
 * display ratings without aggregating reviews on every read.
 */
@Service
public class ReviewService {

    private final ProductReviewRepository reviewRepository;
    private final ProductRepository productRepository;
    private final OrderItemRepository orderItemRepository;
    private final UserRepository userRepository;
    private final CatalogCacheEvictor cacheEvictor;

    public ReviewService(ProductReviewRepository reviewRepository, ProductRepository productRepository,
                         OrderItemRepository orderItemRepository, UserRepository userRepository,
                         CatalogCacheEvictor cacheEvictor) {
        this.reviewRepository = reviewRepository;
        this.productRepository = productRepository;
        this.orderItemRepository = orderItemRepository;
        this.userRepository = userRepository;
        this.cacheEvictor = cacheEvictor;
    }

    @Transactional(readOnly = true)
    public PageResponse<ReviewResponse> getProductReviews(Long productId, Pageable pageable) {
        Product product = productRepository.findById(productId)
                .filter(Product::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Product", productId));
        return PageResponse.from(reviewRepository.findByProductId(product.getId(), pageable), ReviewMapper::toResponse);
    }

    @Transactional
    public ReviewResponse create(Long productId, Long userId, ReviewRequest request) {
        Product product = productRepository.findById(productId)
                .filter(Product::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("Product", productId));
        if (reviewRepository.existsByProductIdAndUserId(productId, userId)) {
            throw new DuplicateResourceException("You have already reviewed this product; update your existing review instead");
        }
        if (!orderItemRepository.hasPurchased(userId, productId, OrderStatus.DELIVERED)) {
            throw new BusinessRuleException("REVIEW_NOT_ELIGIBLE",
                    "Only customers who have received this product can review it");
        }
        ProductReview review = new ProductReview();
        review.setProduct(product);
        review.setUser(userRepository.getReferenceById(userId));
        apply(review, request);
        reviewRepository.saveAndFlush(review);
        Long reviewId = review.getId();
        refreshRating(productId);
        return load(reviewId);
    }

    @Transactional
    public ReviewResponse update(Long reviewId, Long userId, ReviewRequest request) {
        ProductReview review = reviewRepository.findWithUserAndProductById(reviewId)
                .filter(r -> r.getUser().getId().equals(userId))
                .orElseThrow(() -> new ResourceNotFoundException("Review", reviewId));
        apply(review, request);
        reviewRepository.flush();
        refreshRating(review.getProduct().getId());
        return load(reviewId);
    }

    /** Authors may delete their own reviews; administrators may delete any review (moderation). */
    @Transactional
    public void delete(Long reviewId, Long userId, boolean isAdmin) {
        ProductReview review = reviewRepository.findWithUserAndProductById(reviewId)
                .filter(r -> isAdmin || r.getUser().getId().equals(userId))
                .orElseThrow(() -> new ResourceNotFoundException("Review", reviewId));
        Long productId = review.getProduct().getId();
        reviewRepository.delete(review);
        reviewRepository.flush();
        refreshRating(productId);
    }

    private void apply(ProductReview review, ReviewRequest request) {
        review.setRating(request.rating());
        review.setTitle(request.title() == null ? null : request.title().trim());
        review.setComment(request.comment() == null ? null : request.comment().trim());
    }

    private void refreshRating(Long productId) {
        productRepository.refreshRatingSummary(productId);
        cacheEvictor.evictCatalogAfterCommit(List.of(productId));
    }

    private ReviewResponse load(Long reviewId) {
        return reviewRepository.findWithUserAndProductById(reviewId)
                .map(ReviewMapper::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Review", reviewId));
    }
}
