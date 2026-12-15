package com.shopsphere.entity;

import java.util.EnumSet;
import java.util.Set;

/**
 * Order lifecycle as an explicit state machine.
 * <pre>
 * PENDING ──► CONFIRMED ──► PROCESSING ──► SHIPPED ──► DELIVERED
 *    │            │             │
 *    └────────────┴─────────────┴──────► CANCELLED
 * </pre>
 */
public enum OrderStatus {
    PENDING,
    CONFIRMED,
    PROCESSING,
    SHIPPED,
    DELIVERED,
    CANCELLED;

    public Set<OrderStatus> allowedTransitions() {
        return switch (this) {
            case PENDING -> EnumSet.of(CONFIRMED, CANCELLED);
            case CONFIRMED -> EnumSet.of(PROCESSING, CANCELLED);
            case PROCESSING -> EnumSet.of(SHIPPED, CANCELLED);
            case SHIPPED -> EnumSet.of(DELIVERED);
            case DELIVERED, CANCELLED -> EnumSet.noneOf(OrderStatus.class);
        };
    }

    public boolean canTransitionTo(OrderStatus target) {
        return allowedTransitions().contains(target);
    }

    /** Customers may cancel only before the warehouse starts working on the order. */
    public boolean isCustomerCancellable() {
        return this == PENDING || this == CONFIRMED;
    }
}
