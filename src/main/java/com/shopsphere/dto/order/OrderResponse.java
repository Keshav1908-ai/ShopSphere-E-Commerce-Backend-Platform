package com.shopsphere.dto.order;

import com.shopsphere.entity.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderResponse(
        Long id,
        String orderNumber,
        Long userId,
        OrderStatus status,
        BigDecimal subtotal,
        BigDecimal taxAmount,
        BigDecimal shippingFee,
        BigDecimal totalAmount,
        String shippingAddress,
        String cancelReason,
        List<OrderItemResponse> items,
        Instant createdAt,
        Instant updatedAt) {
}
