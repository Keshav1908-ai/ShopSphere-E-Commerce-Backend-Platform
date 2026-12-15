package com.shopsphere.repository;

import com.shopsphere.entity.Product;
import com.shopsphere.entity.ProductStatus;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {

    /** Listing/search: category is joined in the same query, avoiding one extra query per row (N+1). */
    @Override
    @EntityGraph(attributePaths = "category")
    Page<Product> findAll(Specification<Product> spec, Pageable pageable);

    @EntityGraph(attributePaths = "category")
    Optional<Product> findWithCategoryById(Long id);

    @EntityGraph(attributePaths = "category")
    List<Product> findByStatus(ProductStatus status, Pageable pageable);

    boolean existsBySku(String sku);

    boolean existsBySkuAndIdNot(String sku, Long id);

    long countByCategoryId(Long categoryId);

    /**
     * Pessimistically locks the given products ({@code SELECT ... FOR UPDATE}).
     * Rows are always locked in ascending id order so that two orders containing the same
     * products cannot deadlock each other.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
    @Query("select p from Product p where p.id in :ids order by p.id")
    List<Product> findAllByIdInForUpdate(@Param("ids") Collection<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
    @Query("select p from Product p where p.id = :id")
    Optional<Product> findByIdForUpdate(@Param("id") Long id);

    /**
     * Recomputes the denormalised rating summary in a single statement. Bumping the version
     * makes any concurrent admin edit based on a stale copy fail its optimistic-lock check.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE products p SET
                average_rating = COALESCE((SELECT ROUND(AVG(r.rating)::numeric, 2)
                                           FROM product_reviews r WHERE r.product_id = p.id), 0),
                review_count   = (SELECT COUNT(*) FROM product_reviews r WHERE r.product_id = p.id),
                version        = p.version + 1,
                updated_at     = now()
            WHERE p.id = :productId
            """, nativeQuery = true)
    int refreshRatingSummary(@Param("productId") Long productId);
}
