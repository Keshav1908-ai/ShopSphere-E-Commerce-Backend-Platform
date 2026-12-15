package com.shopsphere.dto.product;

import java.math.BigDecimal;

/** Optional listing filters. All fields may be null. */
public record ProductFilter(String query, Long categoryId, BigDecimal minPrice, BigDecimal maxPrice) {

    public static ProductFilter empty() {
        return new ProductFilter(null, null, null, null);
    }

    public ProductFilter withCategory(Long id) {
        return new ProductFilter(query, id, minPrice, maxPrice);
    }

    public ProductFilter withQuery(String q) {
        return new ProductFilter(q, categoryId, minPrice, maxPrice);
    }

    /** Deterministic cache-key fragment, e.g. {@code q=phone;cat=1;min=10;max=*}. */
    public String cacheKey() {
        return "q=" + (query == null ? "" : query.trim().toLowerCase())
                + ";cat=" + (categoryId == null ? "*" : categoryId)
                + ";min=" + (minPrice == null ? "*" : minPrice.stripTrailingZeros().toPlainString())
                + ";max=" + (maxPrice == null ? "*" : maxPrice.stripTrailingZeros().toPlainString());
    }
}
