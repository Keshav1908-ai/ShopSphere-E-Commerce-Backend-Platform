package com.shopsphere.cache;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Collection;
import java.util.List;

/**
 * Explicit cache invalidation, executed <b>after the database transaction commits</b>.
 * <p>
 * Evicting before (or during) the transaction would allow a concurrent reader to re-populate
 * the cache with the old, still-committed row in between, leaving stale data cached until TTL
 * expiry. Evicting after commit closes that window, and a rolled-back change does not evict
 * anything needlessly.
 * <p>
 * Policy:
 * <ul>
 *   <li>Admin catalogue changes (create/update/deactivate, category changes) evict the affected
 *       product entries and clear all product listing caches.</li>
 *   <li>Stock changes caused by orders evict only the product detail entries. Listing caches
 *       have short TTLs and may show slightly stale stock; the authoritative stock check always
 *       happens against PostgreSQL under a row lock at checkout.</li>
 * </ul>
 */
@Component
public class CatalogCacheEvictor {

    private static final Logger log = LoggerFactory.getLogger(CatalogCacheEvictor.class);

    private final CacheManager cacheManager;

    public CatalogCacheEvictor(CacheManager cacheManager) {
        this.cacheManager = cacheManager;
    }

    /** Product detail entries only (stock / rating changes). */
    public void evictProductsAfterCommit(Collection<Long> productIds) {
        List<Long> ids = List.copyOf(productIds);
        afterCommit(() -> ids.forEach(id -> evict(CacheNames.PRODUCT, id)));
    }

    /** Product detail entries plus every product listing cache (admin catalogue changes). */
    public void evictCatalogAfterCommit(Collection<Long> productIds) {
        List<Long> ids = List.copyOf(productIds);
        afterCommit(() -> {
            ids.forEach(id -> evict(CacheNames.PRODUCT, id));
            CacheNames.PRODUCT_LISTINGS.forEach(this::clear);
        });
    }

    /** Category changes: category caches, plus all product caches (they embed the category name). */
    public void evictCategoriesAfterCommit() {
        afterCommit(() -> {
            clear(CacheNames.CATEGORIES);
            clear(CacheNames.CATEGORY);
            clear(CacheNames.PRODUCT);
            CacheNames.PRODUCT_LISTINGS.forEach(this::clear);
        });
    }

    private void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private void evict(String cacheName, Object key) {
        Cache cache = cacheManager.getCache(cacheName);
        if (cache == null) {
            return;
        }
        try {
            cache.evict(key);
        } catch (RuntimeException e) {
            log.warn("Cache EVICT failed for {}::{}: {}", cacheName, key, e.getMessage());
        }
    }

    private void clear(String cacheName) {
        Cache cache = cacheManager.getCache(cacheName);
        if (cache == null) {
            return;
        }
        try {
            cache.clear();
        } catch (RuntimeException e) {
            log.warn("Cache CLEAR failed for {}: {}", cacheName, e.getMessage());
        }
    }
}
