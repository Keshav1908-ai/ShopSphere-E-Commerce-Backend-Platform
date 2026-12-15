package com.shopsphere.service;

import com.shopsphere.config.AppProperties;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Single source of truth for order arithmetic, shared by cart estimates and checkout. */
@Service
public class PricingService {

    private final AppProperties.Order config;

    public PricingService(AppProperties properties) {
        this.config = properties.order();
    }

    public Pricing price(BigDecimal subtotal) {
        BigDecimal normalized = subtotal.setScale(2, RoundingMode.HALF_UP);
        BigDecimal tax = normalized.multiply(config.taxRate()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal shipping = normalized.signum() == 0 || normalized.compareTo(config.freeShippingThreshold()) >= 0
                ? BigDecimal.ZERO.setScale(2)
                : config.shippingFee().setScale(2, RoundingMode.HALF_UP);
        return new Pricing(normalized, tax, shipping, normalized.add(tax).add(shipping));
    }

    public int maxQuantityPerItem() {
        return config.maxQuantityPerItem();
    }

    public record Pricing(BigDecimal subtotal, BigDecimal tax, BigDecimal shipping, BigDecimal total) {
    }
}
