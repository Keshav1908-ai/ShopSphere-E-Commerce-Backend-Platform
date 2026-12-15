package com.shopsphere.dto.cart;

import java.math.BigDecimal;
import java.util.List;

/**
 * Cart contents with a price estimate. Final amounts are recalculated from current prices
 * when the order is placed.
 */
public record CartResponse(
        Long id,
        List<CartItemResponse> items,
        int totalItems,
        BigDecimal subtotal,
        BigDecimal estimatedTax,
        BigDecimal estimatedShipping,
        BigDecimal estimatedTotal,
        boolean checkoutReady) {
}
