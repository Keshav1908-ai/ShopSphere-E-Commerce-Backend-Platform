package com.shopsphere.cache;

import org.springframework.data.domain.Pageable;

/** Deterministic cache-key fragments, referenced from {@code @Cacheable} SpEL expressions. */
public final class CacheKeys {

    private CacheKeys() {
    }

    /** e.g. {@code p=0;s=20;sort=price:ASC,id:ASC} */
    public static String page(Pageable pageable) {
        return "p=" + pageable.getPageNumber()
                + ";s=" + pageable.getPageSize()
                + ";sort=" + pageable.getSort().toString().replace(" ", "");
    }
}
