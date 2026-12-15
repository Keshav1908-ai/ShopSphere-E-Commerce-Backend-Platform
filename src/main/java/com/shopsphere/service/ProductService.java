package com.shopsphere.service;

import com.shopsphere.cache.CatalogCacheEvictor;
import com.shopsphere.dto.product.ProductRequest;
import com.shopsphere.dto.product.ProductResponse;
import com.shopsphere.dto.product.ProductUpdateRequest;
import com.shopsphere.entity.Category;
import com.shopsphere.entity.Product;
import com.shopsphere.entity.ProductStatus;
import com.shopsphere.exception.DuplicateResourceException;
import com.shopsphere.exception.ResourceNotFoundException;
import com.shopsphere.inventory.InventoryService;
import com.shopsphere.mapper.ProductMapper;
import com.shopsphere.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/** Write side of the catalogue (admin) plus visibility rules for product detail. */
@Service
public class ProductService {

    private static final Logger log = LoggerFactory.getLogger(ProductService.class);

    private final ProductRepository productRepository;
    private final CategoryService categoryService;
    private final ProductQueryService queryService;
    private final InventoryService inventoryService;
    private final CatalogCacheEvictor cacheEvictor;

    public ProductService(ProductRepository productRepository, CategoryService categoryService,
                          ProductQueryService queryService, InventoryService inventoryService,
                          CatalogCacheEvictor cacheEvictor) {
        this.productRepository = productRepository;
        this.categoryService = categoryService;
        this.queryService = queryService;
        this.inventoryService = inventoryService;
        this.cacheEvictor = cacheEvictor;
    }

    /** Inactive products are visible to administrators only; others get 404. */
    public ProductResponse getVisibleProduct(Long id, boolean viewerIsAdmin) {
        ProductResponse product = queryService.getProduct(id);
        if (product.status() != ProductStatus.ACTIVE && !viewerIsAdmin) {
            throw new ResourceNotFoundException("Product", id);
        }
        return product;
    }

    @Transactional
    public ProductResponse create(ProductRequest request, Long adminId) {
        String sku = normalizeSku(request.sku());
        if (productRepository.existsBySku(sku)) {
            throw new DuplicateResourceException("A product with SKU " + sku + " already exists");
        }
        Category category = categoryService.find(request.categoryId());

        Product product = new Product();
        product.setName(request.name().trim());
        product.setDescription(request.description());
        product.setSku(sku);
        product.setPrice(request.price());
        product.setCategory(category);
        product.setStockQuantity(request.stockQuantity());
        product.setImageUrl(request.imageUrl());
        product.setStatus(request.status() == null ? ProductStatus.ACTIVE : request.status());
        productRepository.save(product);
        inventoryService.recordInitialStock(product, adminId);

        cacheEvictor.evictCatalogAfterCommit(List.of(product.getId()));
        log.info("Admin {} created product {} ({})", adminId, product.getId(), sku);
        return ProductMapper.toResponse(product);
    }

    @Transactional
    public ProductResponse update(Long id, ProductUpdateRequest request, Long adminId) {
        Product product = productRepository.findWithCategoryById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product", id));
        String sku = normalizeSku(request.sku());
        if (productRepository.existsBySkuAndIdNot(sku, id)) {
            throw new DuplicateResourceException("A product with SKU " + sku + " already exists");
        }
        if (!product.getCategory().getId().equals(request.categoryId())) {
            product.setCategory(categoryService.find(request.categoryId()));
        }
        product.setName(request.name().trim());
        product.setDescription(request.description());
        product.setSku(sku);
        product.setPrice(request.price());
        product.setImageUrl(request.imageUrl());
        product.setStatus(request.status());
        productRepository.flush();

        cacheEvictor.evictCatalogAfterCommit(List.of(id));
        log.info("Admin {} updated product {}", adminId, id);
        return ProductMapper.toResponse(product);
    }

    /**
     * Soft delete: the product becomes INACTIVE and disappears from the storefront. Rows are kept
     * because historical order lines and reviews reference them.
     */
    @Transactional
    public void deactivate(Long id, Long adminId) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product", id));
        product.setStatus(ProductStatus.INACTIVE);
        cacheEvictor.evictCatalogAfterCommit(List.of(id));
        log.info("Admin {} deactivated product {}", adminId, id);
    }

    private static String normalizeSku(String sku) {
        return sku.trim().toUpperCase(Locale.ROOT);
    }
}
