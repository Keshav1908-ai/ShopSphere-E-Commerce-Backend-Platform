package com.shopsphere.dto.product;

/**
 * Whitelist of sortable product fields exposed by the API. Mapping API names to entity
 * properties prevents clients from sorting on arbitrary (or unindexed) columns.
 */
public enum ProductSortField {
    NEWEST("createdAt"),
    PRICE("price"),
    POPULARITY("soldCount"),
    NAME("name"),
    RATING("averageRating");

    private final String property;

    ProductSortField(String property) {
        this.property = property;
    }

    public String property() {
        return property;
    }
}
