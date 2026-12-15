package com.shopsphere.unit;

import com.shopsphere.config.AppProperties;
import com.shopsphere.entity.Role;
import com.shopsphere.entity.RoleName;
import com.shopsphere.entity.User;
import com.shopsphere.security.JwtService;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef0123".getBytes());
    private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");

    static AppProperties props(String secret) {
        return new AppProperties(
                new AppProperties.Jwt(secret, "shopsphere", Duration.ofMinutes(15), Duration.ofDays(7)),
                new AppProperties.Cors(List.of()),
                new AppProperties.RateLimit(false, 10, Duration.ofMinutes(1), List.of()),
                new AppProperties.Cache(true, Duration.ofMinutes(10), Map.of()),
                new AppProperties.Order(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 100),
                null);
    }

    private static User user() {
        User user = new User();
        user.setId(42L);
        user.setEmail("jane@example.com");
        user.getRoles().add(new Role(RoleName.ADMIN));
        user.getRoles().add(new Role(RoleName.CUSTOMER));
        return user;
    }

    @Test
    void roundTripsClaims() {
        JwtService service = new JwtService(props(SECRET), Clock.fixed(NOW, ZoneOffset.UTC));
        JwtService.ParsedToken parsed = service.parse(service.generateAccessToken(user()));

        assertThat(parsed.user().id()).isEqualTo(42L);
        assertThat(parsed.user().email()).isEqualTo("jane@example.com");
        assertThat(parsed.user().roles()).containsExactlyInAnyOrder("ADMIN", "CUSTOMER");
        assertThat(parsed.user().isAdmin()).isTrue();
        assertThat(parsed.tokenId()).isNotBlank();
        assertThat(parsed.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
        assertThat(service.accessTokenTtlSeconds()).isEqualTo(900);
    }

    @Test
    void rejectsExpiredTokens() {
        String token = new JwtService(props(SECRET), Clock.fixed(NOW, ZoneOffset.UTC)).generateAccessToken(user());
        JwtService later = new JwtService(props(SECRET), Clock.fixed(NOW.plus(Duration.ofMinutes(16)), ZoneOffset.UTC));
        assertThatThrownBy(() -> later.parse(token)).isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void rejectsTokensSignedWithAnotherKeyOrTampered() {
        String otherSecret = Base64.getEncoder().encodeToString("ffffffffffffffffffffffffffffffffffff".getBytes());
        String foreign = new JwtService(props(otherSecret), Clock.fixed(NOW, ZoneOffset.UTC)).generateAccessToken(user());
        JwtService service = new JwtService(props(SECRET), Clock.fixed(NOW, ZoneOffset.UTC));
        assertThatThrownBy(() -> service.parse(foreign)).isInstanceOf(JwtException.class);

        String token = service.generateAccessToken(user());
        String tampered = token.substring(0, token.length() - 4) + "AAAA";
        assertThatThrownBy(() -> service.parse(tampered)).isInstanceOf(JwtException.class);
    }

    @Test
    void refusesWeakSecretsAtStartup() {
        String weak = Base64.getEncoder().encodeToString("too-short".getBytes());
        assertThatThrownBy(() -> new JwtService(props(weak), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes");
    }
}
