package com.shopsphere.mapper;

import com.shopsphere.dto.order.OrderItemResponse;
import com.shopsphere.dto.order.OrderResponse;
import com.shopsphere.entity.Order;
import com.shopsphere.entity.OrderItem;

public final class OrderMapper {

    private OrderMapper() {
    }

    public static OrderResponse toResponse(Order order) {
        return new OrderResponse(
                order.getId(),
                order.getOrderNumber(),
                order.getUser().getId(),
                order.getStatus(),
                order.getSubtotal(),
                order.getTaxAmount(),
                order.getShippingFee(),
                order.getTotalAmount(),
                order.getShippingAddress(),
                order.getCancelReason(),
                order.getItems().stream().map(OrderMapper::toItemResponse).toList(),
                order.getCreatedAt(),
                order.getUpdatedAt());
    }

    public static OrderItemResponse toItemResponse(OrderItem item) {
        return new OrderItemResponse(item.getId(), item.getProduct().getId(), item.getProductName(), item.getSku(),
                item.getUnitPrice(), item.getQuantity(), item.getLineTotal());
    }
}
