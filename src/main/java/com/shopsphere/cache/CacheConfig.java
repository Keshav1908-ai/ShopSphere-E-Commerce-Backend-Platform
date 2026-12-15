package com.shopsphere.cache;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.type.TypeFactory;
import com.shopsphere.config.AppProperties;
import com.shopsphere.dto.category.CategoryResponse;
import com.shopsphere.dto.common.PageResponse;
import com.shopsphere.dto.product.ProductResponse;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.TimeoutOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.data.redis.LettuceClientConfigurationBuilderCustomizer;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.BatchStrategies;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.Jackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import org.springframework.data.redis.serializer.StringRedisSerializer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Redis-backed, cache-aside caching via Spring's cache abstraction.
 * <ul>
 *   <li>Per-cache TTLs ({@code shopsphere.cache.ttl.*}).</li>
 *   <li>Typed JSON values per cache - no Java serialisation, no polymorphic type metadata.</li>
 *   <li>Clearing a cache uses SCAN instead of the blocking KEYS command.</li>
 *   <li>{@code shopsphere.cache.enabled=false} swaps in a no-op cache manager, which is how the
 *       "cache disabled" benchmarks are run without code changes.</li>
 *   <li>Redis failures degrade to database reads (see {@link LoggingCacheErrorHandler}).</li>
 * </ul>
 */
@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(CacheConfig.class);

    @Bean
    public CacheManager cacheManager(RedisConnectionFactory connectionFactory,
                                     ObjectMapper objectMapper,
                                     AppProperties properties) {
        AppProperties.Cache cacheProps = properties.cache();
        if (!cacheProps.enabled()) {
            log.warn("Application caching is DISABLED (shopsphere.cache.enabled=false); all reads hit PostgreSQL");
            return new NoOpCacheManager();
        }

        ObjectMapper mapper = objectMapper.copy();
        TypeFactory types = mapper.getTypeFactory();
        JavaType productPage = types.constructParametricType(PageResponse.class, ProductResponse.class);

        Map<String, JavaType> valueTypes = Map.of(
                CacheNames.PRODUCT, types.constructType(ProductResponse.class),
                CacheNames.PRODUCT_LIST, productPage,
                CacheNames.PRODUCT_SEARCH, productPage,
                CacheNames.CATEGORY_PRODUCTS, productPage,
                CacheNames.POPULAR_PRODUCTS, types.constructCollectionType(List.class, ProductResponse.class),
                CacheNames.CATEGORIES, types.constructCollectionType(List.class, CategoryResponse.class),
                CacheNames.CATEGORY, types.constructType(CategoryResponse.class));

        Map<String, RedisCacheConfiguration> configs = new HashMap<>();
        valueTypes.forEach((name, type) -> configs.put(name, RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(cacheProps.ttlFor(name))
                .disableCachingNullValues()
                .computePrefixWith(cacheName -> CacheNames.KEY_PREFIX + cacheName + "::")
                .serializeKeysWith(SerializationPair.fromSerializer(new StringRedisSerializer()))
                .serializeValuesWith(SerializationPair.fromSerializer(new Jackson2JsonRedisSerializer<>(mapper, type)))));

        RedisCacheWriter writer = RedisCacheWriter.nonLockingRedisCacheWriter(connectionFactory, BatchStrategies.scan(500));
        return RedisCacheManager.builder(writer)
                .withInitialCacheConfigurations(configs)
                .disableCreateOnMissingCache()
                .enableStatistics()
                .build();
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new LoggingCacheErrorHandler();
    }

    /**
     * While Redis is unreachable, reject commands immediately instead of queueing them until the
     * command timeout. Without this, every cached request would stall for the full timeout during
     * a Redis outage.
     */
    @Bean
    public LettuceClientConfigurationBuilderCustomizer lettuceFailFastCustomizer() {
        return builder -> builder.clientOptions(ClientOptions.builder()
                .autoReconnect(true)
                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                .timeoutOptions(TimeoutOptions.enabled())
                .build());
    }
}
