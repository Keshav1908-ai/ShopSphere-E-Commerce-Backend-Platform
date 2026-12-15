package com.shopsphere.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Strongly typed, validated view of the {@code shopsphere.*} configuration tree.
 * The application fails fast at startup if a required value (e.g. the JWT secret) is missing.
 */
@Validated
@ConfigurationProperties(prefix = "shopsphere")
public record AppProperties(
        @Valid @NotNull Jwt jwt,
        @Valid @NotNull Cors cors,
        @Valid @NotNull RateLimit rateLimit,
        @Valid @NotNull Cache cache,
        @Valid @NotNull Order order,
        @Valid Admin admin) {

    public record Jwt(
            @NotBlank(message = "JWT_SECRET must be configured") String secret,
            @NotBlank String issuer,
            @NotNull Duration accessTokenTtl,
            @NotNull Duration refreshTokenTtl) {
    }

    public record Cors(List<String> allowedOrigins) {
        public Cors {
            allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
        }
    }

    public record RateLimit(
            boolean enabled,
            @Min(1) int maxRequests,
            @NotNull Duration window,
            List<String> paths) {
        public RateLimit {
            paths = paths == null ? List.of() : List.copyOf(paths);
        }
    }

    public record Cache(
            boolean enabled,
            @NotNull Duration defaultTtl,
            Map<String, Duration> ttl) {
        public Cache {
            ttl = ttl == null ? Map.of() : Map.copyOf(ttl);
        }

        public Duration ttlFor(String cacheName) {
            return ttl.getOrDefault(cacheName, defaultTtl);
        }
    }

    public record Order(
            @NotNull @DecimalMin("0.0") BigDecimal taxRate,
            @NotNull @DecimalMin("0.0") BigDecimal shippingFee,
            @NotNull @DecimalMin("0.0") BigDecimal freeShippingThreshold,
            @Min(1) int maxQuantityPerItem) {
    }

    public record Admin(String email, String password) {
    }
}
