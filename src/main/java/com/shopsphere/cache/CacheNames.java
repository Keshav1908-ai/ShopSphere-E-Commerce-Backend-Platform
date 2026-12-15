package com.shopsphere.cache;

import java.util.List;

/**
 * Cache names. Redis keys are {@code shopsphere:v1:<cacheName>::<key>}, for example
 * {@code shopsphere:v1:product::42} or
 * {@code shopsphere:v1:productList::q=;cat=*;min=*;max=*|p=0;s=20;sort=createdAt:DESC,id:ASC}.
 */
public final class CacheNames {

    public static final String KEY_PREFIX = "shopsphere:v1:";

    public static final String PRODUCT = "product";
    public static final String PRODUCT_LIST = "productList";
    public static final String PRODUCT_SEARCH = "productSearch";
    public static final String CATEGORY_PRODUCTS = "categoryProducts";
    public static final String POPULAR_PRODUCTS = "popularProducts";
    public static final String CATEGORIES = "categories";
    public static final String CATEGORY = "category";

    /** Caches holding lists/pages of products; cleared together whenever the catalogue changes. */
    public static final List<String> PRODUCT_LISTINGS =
            List.of(PRODUCT_LIST, PRODUCT_SEARCH, CATEGORY_PRODUCTS, POPULAR_PRODUCTS);

    private CacheNames() {
    }
}
