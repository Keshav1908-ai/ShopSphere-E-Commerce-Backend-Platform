package com.shopsphere.security;

import com.shopsphere.config.AppProperties;
import com.shopsphere.entity.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Issues and verifies HMAC-SHA signed JWT access tokens.
 * The signing key comes from the JWT_SECRET environment variable (base64, at least 256 bits).
 */
@Service
public class JwtService {

    private static final int MIN_KEY_BYTES = 32;
    private static final String CLAIM_EMAIL = "email";
    private static final String CLAIM_ROLES = "roles";

    private final SecretKey signingKey;
    private final String issuer;
    private final Duration accessTokenTtl;
    private final Clock clock;

    public JwtService(AppProperties properties, Clock clock) {
        AppProperties.Jwt jwt = properties.jwt();
        byte[] keyBytes;
        try {
            keyBytes = Decoders.BASE64.decode(jwt.secret());
        } catch (RuntimeException e) {
            throw new IllegalStateException("JWT_SECRET must be base64-encoded", e);
        }
        if (keyBytes.length < MIN_KEY_BYTES) {
            throw new IllegalStateException("JWT_SECRET must decode to at least " + MIN_KEY_BYTES + " bytes");
        }
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        this.issuer = jwt.issuer();
        this.accessTokenTtl = jwt.accessTokenTtl();
        this.clock = clock;
    }

    public String generateAccessToken(User user) {
        Instant now = clock.instant();
        List<String> roles = user.getRoles().stream().map(r -> r.getName().name()).sorted().toList();
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(issuer)
                .subject(String.valueOf(user.getId()))
                .claim(CLAIM_EMAIL, user.getEmail())
                .claim(CLAIM_ROLES, roles)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(accessTokenTtl)))
                .signWith(signingKey)
                .compact();
    }

    public long accessTokenTtlSeconds() {
        return accessTokenTtl.toSeconds();
    }

    /**
     * Verifies signature, issuer and expiry.
     *
     * @throws ExpiredJwtException if the token has expired
     * @throws JwtException        for any other invalid token
     */
    public ParsedToken parse(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .requireIssuer(issuer)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload();

        Set<String> roles = new HashSet<>();
        Object rawRoles = claims.get(CLAIM_ROLES);
        if (rawRoles instanceof Collection<?> collection) {
            collection.forEach(r -> roles.add(String.valueOf(r)));
        }
        AuthenticatedUser user = new AuthenticatedUser(
                Long.valueOf(claims.getSubject()), claims.get(CLAIM_EMAIL, String.class), roles);
        return new ParsedToken(user, claims.getId(), claims.getExpiration().toInstant());
    }

    public record ParsedToken(AuthenticatedUser user, String tokenId, Instant expiresAt) {
    }
}
