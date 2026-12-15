package com.shopsphere.dto.payment;

import com.shopsphere.entity.PaymentMethod;
import com.shopsphere.entity.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentResponse(
        Long id,
        Long orderId,
        String orderNumber,
        String transactionId,
        BigDecimal amount,
        PaymentStatus status,
        PaymentMethod method,
        String failureReason,
        Instant createdAt,
        Instant updatedAt) {
}
