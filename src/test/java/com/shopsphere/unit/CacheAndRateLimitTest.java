package com.shopsphere.unit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shopsphere.cache.CacheNames;
import com.shopsphere.cache.CatalogCacheEvictor;
import com.shopsphere.config.AppProperties;
import com.shopsphere.security.JsonErrorWriter;
import com.shopsphere.security.RateLimitFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CacheAndRateLimitTest {

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void evictionIsDeferredUntilAfterCommit() {
        CacheManager manager = mock(CacheManager.class);
        Cache productCache = mock(Cache.class);
        when(manager.getCache(CacheNames.PRODUCT)).thenReturn(productCache);
        CatalogCacheEvictor evictor = new CatalogCacheEvictor(manager);

        TransactionSynchronizationManager.initSynchronization();
        evictor.evictProductsAfterCommit(List.of(42L));
        verify(productCache, never()).evict(42L);

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }
        verify(productCache).evict(42L);
    }

    @Test
    void evictionFailuresAreSwallowed() {
        CacheManager manager = mock(CacheManager.class);
        Cache productCache = mock(Cache.class);
        when(manager.getCache(CacheNames.PRODUCT)).thenReturn(productCache);
        doThrow(new RuntimeException("Redis down")).when(productCache).evict(1L);

        new CatalogCacheEvictor(manager).evictProductsAfterCommit(List.of(1L)); // no transaction: runs now, must not throw
        verify(productCache).evict(1L);
    }

    @Test
    void rateLimiterBlocksAfterLimitWithinWindowAndResetsAfterwards() throws Exception {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-15T10:00:00Z"));
        RateLimitFilter filter = new RateLimitFilter(
                new AppProperties.RateLimit(true, 3, Duration.ofMinutes(1), List.of("/api/auth/login")),
                clock, new JsonErrorWriter(new ObjectMapper().findAndRegisterModules()));

        for (int i = 0; i < 3; i++) {
            assertThat(call(filter, "/api/auth/login").getStatus()).isEqualTo(200);
        }
        MockHttpServletResponse blocked = call(filter, "/api/auth/login");
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getHeader("Retry-After")).isEqualTo("60");
        assertThat(blocked.getContentAsString()).contains("RATE_LIMIT_EXCEEDED");

        assertThat(call(filter, "/api/products").getStatus()).as("other paths unaffected").isEqualTo(200);

        clock.advance(Duration.ofSeconds(61));
        assertThat(call(filter, "/api/auth/login").getStatus()).isEqualTo(200);
    }

    private static MockHttpServletResponse call(RateLimitFilter filter, String path) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setRemoteAddr("10.0.0.1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }

    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
