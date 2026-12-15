package com.shopsphere.dto.inventory;

import com.shopsphere.entity.InventoryTransactionType;

import java.time.Instant;

public record InventoryTransactionResponse(
        Long id,
        Long productId,
        int quantityChange,
        int stockAfter,
        InventoryTransactionType type,
        String reference,
        String note,
        Long performedBy,
        Instant createdAt) {
}
