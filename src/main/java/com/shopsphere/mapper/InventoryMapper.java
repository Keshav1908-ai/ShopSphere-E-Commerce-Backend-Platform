package com.shopsphere.mapper;

import com.shopsphere.dto.inventory.InventoryTransactionResponse;
import com.shopsphere.entity.InventoryTransaction;

public final class InventoryMapper {

    private InventoryMapper() {
    }

    public static InventoryTransactionResponse toResponse(InventoryTransaction tx) {
        return new InventoryTransactionResponse(tx.getId(), tx.getProduct().getId(), tx.getQuantityChange(),
                tx.getStockAfter(), tx.getType(), tx.getReference(), tx.getNote(), tx.getPerformedBy(),
                tx.getCreatedAt());
    }
}
