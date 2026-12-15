package com.shopsphere.controller;

import com.shopsphere.config.OpenApiConfig;
import com.shopsphere.dto.common.ApiResponse;
import com.shopsphere.dto.common.PageResponse;
import com.shopsphere.dto.inventory.InventoryTransactionResponse;
import com.shopsphere.dto.inventory.StockAdjustmentRequest;
import com.shopsphere.inventory.InventoryService;
import com.shopsphere.security.AuthenticatedUser;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/inventory/products/{productId}")
@Tag(name = "Admin - Inventory")
@SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
public class AdminInventoryController {

    private final InventoryService inventoryService;

    public AdminInventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @PostMapping("/adjustments")
    @Operation(summary = "Adjust stock", description = "Positive values add stock, negative remove it. "
            + "Runs under a row lock; stock can never go below zero (409).")
    public ResponseEntity<ApiResponse<InventoryTransactionResponse>> adjust(@PathVariable Long productId,
                                                                            @Valid @RequestBody StockAdjustmentRequest request,
                                                                            @AuthenticationPrincipal AuthenticatedUser admin) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Stock adjusted", inventoryService.adjustStock(productId, request, admin.id())));
    }

    @GetMapping("/transactions")
    @Operation(summary = "Inventory audit trail of a product, newest first")
    public ApiResponse<PageResponse<InventoryTransactionResponse>> history(@PathVariable Long productId,
                                                                           @RequestParam(defaultValue = "0") @Min(0) int page,
                                                                           @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        var pageable = PageRequests.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        return ApiResponse.ok("Inventory transactions retrieved", inventoryService.history(productId, pageable));
    }
}
