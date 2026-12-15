package com.shopsphere.dto.order;

import com.shopsphere.entity.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;

/** Compact order row for listings; built directly by a JPQL constructor expression. */
public record OrderSummaryResponse(
        Long id,
        String orderNumber,
        OrderStatus status,
        BigDecimal totalAmount,
        Integer itemCount,
        Instant createdAt) {
}
