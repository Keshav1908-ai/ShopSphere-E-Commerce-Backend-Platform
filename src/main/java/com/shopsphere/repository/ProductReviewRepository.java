package com.shopsphere.repository;

import com.shopsphere.entity.ProductReview;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ProductReviewRepository extends JpaRepository<ProductReview, Long> {

    @EntityGraph(attributePaths = "user")
    Page<ProductReview> findByProductId(Long productId, Pageable pageable);

    @EntityGraph(attributePaths = {"user", "product"})
    Optional<ProductReview> findWithUserAndProductById(Long id);

    boolean existsByProductIdAndUserId(Long productId, Long userId);
}
