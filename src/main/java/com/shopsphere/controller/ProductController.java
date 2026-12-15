package com.shopsphere.controller;

import com.shopsphere.config.OpenApiConfig;
import com.shopsphere.dto.common.ApiResponse;
import com.shopsphere.dto.common.PageResponse;
import com.shopsphere.dto.product.ProductFilter;
import com.shopsphere.dto.product.ProductRequest;
import com.shopsphere.dto.product.ProductResponse;
import com.shopsphere.dto.product.ProductSortField;
import com.shopsphere.dto.product.ProductUpdateRequest;
import com.shopsphere.security.AuthenticatedUser;
import com.shopsphere.service.ProductQueryService;
import com.shopsphere.service.ProductService;
import com.shopsphere.util.ConditionalResponses;
import com.shopsphere.util.PageRequests;
import org.springframework.web.context.request.WebRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/products")
@Tag(name = "Products")
public class ProductController {

    private final ProductService productService;
    private final ProductQueryService queryService;
    private final ConditionalResponses conditional;

    public ProductController(ProductService productService, ProductQueryService queryService,
                             ConditionalResponses conditional) {
        this.productService = productService;
        this.queryService = queryService;
        this.conditional = conditional;
    }

    @GetMapping
    @Operation(summary = "List active products",
            description = "Paginated, filterable by name, category and price range, sortable by price, popularity, "
                    + "rating, name or newest. Results are cached in Redis.")
    public ApiResponse<PageResponse<ProductResponse>> list(
            @Parameter(description = "Case-insensitive name filter") @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) @DecimalMin("0.0") BigDecimal minPrice,
            @RequestParam(required = false) @DecimalMin("0.0") BigDecimal maxPrice,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(defaultValue = "NEWEST") ProductSortField sortBy,
            @Parameter(description = "asc or desc") @RequestParam(defaultValue = "desc") String direction) {
        ProductFilter filter = new ProductFilter(q, categoryId, minPrice, maxPrice);
        return ApiResponse.ok("Products retrieved successfully",
                queryService.listProducts(filter, pageable(page, size, sortBy, direction)));
    }

    @GetMapping("/search")
    @Operation(summary = "Search active products by name",
            description = "Substring match backed by a pg_trgm GIN index; the first pages of each query are cached.")
    public ApiResponse<PageResponse<ProductResponse>> search(
            @RequestParam @Size(min = 1, max = 100) String q,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) @DecimalMin("0.0") BigDecimal minPrice,
            @RequestParam(required = false) @DecimalMin("0.0") BigDecimal maxPrice,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(defaultValue = "POPULARITY") ProductSortField sortBy,
            @RequestParam(defaultValue = "desc") String direction) {
        ProductFilter filter = new ProductFilter(q, categoryId, minPrice, maxPrice);
        return ApiResponse.ok("Search completed successfully",
                queryService.search(filter, pageable(page, size, sortBy, direction)));
    }

    @GetMapping("/category/{categoryId}")
    @Operation(summary = "List active products in a category")
    public ApiResponse<PageResponse<ProductResponse>> byCategory(
            @PathVariable Long categoryId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(defaultValue = "NEWEST") ProductSortField sortBy,
            @RequestParam(defaultValue = "desc") String direction) {
        return ApiResponse.ok("Products retrieved successfully",
                queryService.listByCategory(categoryId, pageable(page, size, sortBy, direction)));
    }

    @GetMapping("/popular")
    @Operation(summary = "Best-selling active products")
    public ApiResponse<List<ProductResponse>> popular(@RequestParam(defaultValue = "10") @Min(1) @Max(50) int limit) {
        return ApiResponse.ok("Popular products retrieved successfully", queryService.popular(limit));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get product details", description = "Inactive products are visible to administrators only.")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Found"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Not found")})
    public ResponseEntity<ApiResponse<ProductResponse>> get(@PathVariable Long id,
                                                            @AuthenticationPrincipal AuthenticatedUser viewer,
                                                            WebRequest webRequest) {
        boolean admin = viewer != null && viewer.isAdmin();
        return conditional.okWithEtag(webRequest, "Product retrieved successfully",
                productService.getVisibleProduct(id, admin));
    }

    @PostMapping
    @SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
    @Operation(summary = "Create a product (admin)")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Created"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Not an administrator"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Duplicate SKU")})
    public ResponseEntity<ApiResponse<ProductResponse>> create(@Valid @RequestBody ProductRequest request,
                                                               @AuthenticationPrincipal AuthenticatedUser admin) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Product created successfully", productService.create(request, admin.id())));
    }

    @PutMapping("/{id}")
    @SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
    @Operation(summary = "Update a product (admin)", description = "Stock is changed via the inventory adjustment endpoint.")
    public ApiResponse<ProductResponse> update(@PathVariable Long id, @Valid @RequestBody ProductUpdateRequest request,
                                               @AuthenticationPrincipal AuthenticatedUser admin) {
        return ApiResponse.ok("Product updated successfully", productService.update(id, request, admin.id()));
    }

    @DeleteMapping("/{id}")
    @SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
    @Operation(summary = "Deactivate a product (admin)",
            description = "Soft delete: the product is hidden from the storefront but kept for order history.")
    public ApiResponse<Void> delete(@PathVariable Long id, @AuthenticationPrincipal AuthenticatedUser admin) {
        productService.deactivate(id, admin.id());
        return ApiResponse.ok("Product deactivated successfully");
    }

    /** Whitelisted sort with a stable tie-breaker (id) so that pagination is deterministic. */
    private static Pageable pageable(int page, int size, ProductSortField sortBy, String direction) {
        Sort sort = Sort.by(PageRequests.direction(direction), sortBy.property()).and(Sort.by("id"));
        return PageRequests.of(page, size, sort);
    }
}
