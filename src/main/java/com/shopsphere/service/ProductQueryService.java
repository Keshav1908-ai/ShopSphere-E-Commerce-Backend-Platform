package com.shopsphere.service;

import com.shopsphere.cache.CacheNames;
import com.shopsphere.dto.common.PageResponse;
import com.shopsphere.dto.product.ProductFilter;
import com.shopsphere.dto.product.ProductResponse;
import com.shopsphere.entity.Product;
import com.shopsphere.entity.ProductStatus;
import com.shopsphere.exception.InvalidRequestException;
import com.shopsphere.exception.ResourceNotFoundException;
import com.shopsphere.mapper.ProductMapper;
import com.shopsphere.repository.CategoryRepository;
import com.shopsphere.repository.ProductRepository;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.shopsphere.repository.ProductSpecifications.inCategory;
import static com.shopsphere.repository.ProductSpecifications.isActive;
import static com.shopsphere.repository.ProductSpecifications.nameContains;
import static com.shopsphere.repository.ProductSpecifications.priceAtLeast;
import static com.shopsphere.repository.ProductSpecifications.priceAtMost;

/**
 * Read side of the catalogue. Every public method is cache-aside via {@code @Cacheable}:
 * look in Redis first; on a miss, query PostgreSQL and store the DTO with the cache's TTL.
 * Cached values are immutable response DTOs, never JPA entities.
 */
@Service
@Transactional(readOnly = true)
public class ProductQueryService {

    /** Only the first pages of a search are cached; deep pages are rarely repeated. */
    public static final int MAX_CACHED_SEARCH_PAGE = 4;

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;

    public ProductQueryService(ProductRepository productRepository, CategoryRepository categoryRepository) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
    }

    /** Detail of any product, active or not; visibility rules are applied by the caller. */
    @Cacheable(cacheNames = CacheNames.PRODUCT, key = "#id")
    public ProductResponse getProduct(Long id) {
        return productRepository.findWithCategoryById(id)
                .map(ProductMapper::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Product", id));
    }

    @Cacheable(cacheNames = CacheNames.PRODUCT_LIST,
            key = "#filter.cacheKey() + '|' + T(com.shopsphere.cache.CacheKeys).page(#pageable)")
    public PageResponse<ProductResponse> listProducts(ProductFilter filter, Pageable pageable) {
        validatePriceRange(filter);
        return PageResponse.from(productRepository.findAll(activeProducts(filter), pageable), ProductMapper::toResponse);
    }

    @Cacheable(cacheNames = CacheNames.PRODUCT_SEARCH,
            key = "#filter.cacheKey() + '|' + T(com.shopsphere.cache.CacheKeys).page(#pageable)",
            condition = "#pageable.pageNumber <= T(com.shopsphere.service.ProductQueryService).MAX_CACHED_SEARCH_PAGE")
    public PageResponse<ProductResponse> search(ProductFilter filter, Pageable pageable) {
        if (filter.query() == null || filter.query().isBlank()) {
            throw new InvalidRequestException("Search query 'q' must not be blank");
        }
        validatePriceRange(filter);
        return PageResponse.from(productRepository.findAll(activeProducts(filter), pageable), ProductMapper::toResponse);
    }

    @Cacheable(cacheNames = CacheNames.CATEGORY_PRODUCTS,
            key = "#categoryId + '|' + T(com.shopsphere.cache.CacheKeys).page(#pageable)")
    public PageResponse<ProductResponse> listByCategory(Long categoryId, Pageable pageable) {
        if (!categoryRepository.existsById(categoryId)) {
            throw new ResourceNotFoundException("Category", categoryId);
        }
        Specification<Product> spec = isActive().and(inCategory(categoryId));
        return PageResponse.from(productRepository.findAll(spec, pageable), ProductMapper::toResponse);
    }

    /** Best sellers, served by the index (status, sold_count DESC). */
    @Cacheable(cacheNames = CacheNames.POPULAR_PRODUCTS, key = "#limit")
    public List<ProductResponse> popular(int limit) {
        Sort sort = Sort.by(Sort.Order.desc("soldCount"), Sort.Order.asc("id"));
        return productRepository.findByStatus(ProductStatus.ACTIVE, PageRequest.of(0, limit, sort)).stream()
                .map(ProductMapper::toResponse)
                .toList();
    }

    private static Specification<Product> activeProducts(ProductFilter filter) {
        return isActive()
                .and(nameContains(filter.query()))
                .and(inCategory(filter.categoryId()))
                .and(priceAtLeast(filter.minPrice()))
                .and(priceAtMost(filter.maxPrice()));
    }

    private static void validatePriceRange(ProductFilter filter) {
        if (filter.minPrice() != null && filter.maxPrice() != null
                && filter.minPrice().compareTo(filter.maxPrice()) > 0) {
            throw new InvalidRequestException("minPrice must not be greater than maxPrice");
        }
    }
}
