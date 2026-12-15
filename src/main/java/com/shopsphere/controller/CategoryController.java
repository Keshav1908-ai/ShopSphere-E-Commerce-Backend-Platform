package com.shopsphere.controller;

import com.shopsphere.config.OpenApiConfig;
import com.shopsphere.dto.category.CategoryRequest;
import com.shopsphere.dto.category.CategoryResponse;
import com.shopsphere.dto.common.ApiResponse;
import com.shopsphere.service.CategoryService;
import com.shopsphere.util.ConditionalResponses;
import org.springframework.web.context.request.WebRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/categories")
@Tag(name = "Categories")
public class CategoryController {

    private final CategoryService categoryService;
    private final ConditionalResponses conditional;

    public CategoryController(CategoryService categoryService, ConditionalResponses conditional) {
        this.categoryService = categoryService;
        this.conditional = conditional;
    }

    @GetMapping
    @Operation(summary = "List all categories", description = "Supports If-None-Match / ETag (304 Not Modified).")
    public ResponseEntity<ApiResponse<List<CategoryResponse>>> getAll(WebRequest webRequest) {
        return conditional.okWithEtag(webRequest, "Categories retrieved successfully", categoryService.getAll());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a category")
    public ResponseEntity<ApiResponse<CategoryResponse>> get(@PathVariable Long id, WebRequest webRequest) {
        return conditional.okWithEtag(webRequest, "Category retrieved successfully", categoryService.getById(id));
    }

    @PostMapping
    @SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
    @Operation(summary = "Create a category (admin)")
    public ResponseEntity<ApiResponse<CategoryResponse>> create(@Valid @RequestBody CategoryRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Category created successfully", categoryService.create(request)));
    }

    @PutMapping("/{id}")
    @SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
    @Operation(summary = "Update a category (admin)")
    public ApiResponse<CategoryResponse> update(@PathVariable Long id, @Valid @RequestBody CategoryRequest request) {
        return ApiResponse.ok("Category updated successfully", categoryService.update(id, request));
    }

    @DeleteMapping("/{id}")
    @SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
    @Operation(summary = "Delete a category (admin)", description = "Only allowed when no product references it (422 otherwise).")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        categoryService.delete(id);
        return ApiResponse.ok("Category deleted successfully");
    }
}
