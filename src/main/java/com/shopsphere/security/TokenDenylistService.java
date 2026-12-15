package com.shopsphere.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Revoked access tokens (by JWT id) are kept in Redis until they would have expired anyway,
 * which makes logout take effect immediately for stateless JWTs.
 * <p>
 * Trade-off: if Redis is unavailable, checks fail open (logged) so that a cache outage does not
 * take authentication down. Access tokens are short-lived (15 minutes by default) and refresh
 * tokens are revoked in PostgreSQL, which bounds the exposure.
 */
@Service
public class TokenDenylistService {

    private static final Logger log = LoggerFactory.getLogger(TokenDenylistService.class);
    private static final String KEY_PREFIX = "shopsphere:auth:denylist:";

    private final StringRedisTemplate redis;
    private final Clock clock;

    public TokenDenylistService(StringRedisTemplate redis, Clock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    public void revoke(String tokenId, Instant expiresAt) {
        Duration ttl = Duration.between(clock.instant(), expiresAt);
        if (tokenId == null || ttl.isNegative() || ttl.isZero()) {
            return;
        }
        try {
            redis.opsForValue().set(KEY_PREFIX + tokenId, "1", ttl);
        } catch (RuntimeException e) {
            log.warn("Could not add token to denylist (Redis unavailable): {}", e.getMessage());
        }
    }

    public boolean isRevoked(String tokenId) {
        if (tokenId == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(redis.hasKey(KEY_PREFIX + tokenId));
        } catch (RuntimeException e) {
            log.warn("Could not check token denylist (Redis unavailable): {}", e.getMessage());
            return false;
        }
    }
}
