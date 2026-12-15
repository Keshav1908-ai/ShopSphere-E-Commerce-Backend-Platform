package com.shopsphere.service;

import com.shopsphere.config.AppProperties;
import com.shopsphere.entity.RefreshToken;
import com.shopsphere.entity.User;
import com.shopsphere.exception.AccountDisabledException;
import com.shopsphere.exception.AuthenticationFailedException;
import com.shopsphere.repository.RefreshTokenRepository;
import com.shopsphere.util.SecureTokens;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;

/**
 * Opaque refresh tokens with rotation and reuse detection.
 * <ul>
 *   <li>Only a SHA-256 hash is stored, so a database leak does not leak usable tokens.</li>
 *   <li>Each refresh token is single-use: refreshing revokes it and issues a new one.</li>
 *   <li>Presenting an already-used token signals theft: all of the user's sessions are revoked.</li>
 * </ul>
 */
@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private static final int TOKEN_BYTES = 48;

    private final RefreshTokenRepository repository;
    private final Duration ttl;
    private final Clock clock;

    public RefreshTokenService(RefreshTokenRepository repository, AppProperties properties, Clock clock) {
        this.repository = repository;
        this.ttl = properties.jwt().refreshTokenTtl();
        this.clock = clock;
    }

    @Transactional
    public String issue(User user) {
        String rawToken = SecureTokens.randomToken(TOKEN_BYTES);
        RefreshToken token = new RefreshToken();
        token.setUser(user);
        token.setTokenHash(SecureTokens.sha256Hex(rawToken));
        token.setExpiresAt(clock.instant().plus(ttl));
        repository.save(token);
        return rawToken;
    }

    /**
     * Validates and consumes a refresh token, returning its owner. The caller issues new tokens.
     * {@code noRollbackFor}: the reuse-detection revocation must be committed even though the
     * request itself fails.
     */
    @Transactional(noRollbackFor = {AuthenticationFailedException.class, AccountDisabledException.class})
    public User consume(String rawToken) {
        RefreshToken token = repository.findByTokenHashWithUser(SecureTokens.sha256Hex(rawToken))
                .orElseThrow(() -> new AuthenticationFailedException("Invalid refresh token"));
        User user = token.getUser();

        if (token.isRevoked() || repository.revokeIfActive(token.getId()) == 0) {
            int revoked = repository.revokeAllForUser(user.getId());
            log.warn("Refresh token reuse detected for user {}; revoked {} active token(s)", user.getId(), revoked);
            throw new AuthenticationFailedException("Refresh token has already been used");
        }
        if (token.isExpired(clock.instant())) {
            throw new AuthenticationFailedException("Refresh token has expired");
        }
        if (!user.isActive()) {
            throw new AccountDisabledException();
        }
        return user;
    }

    @Transactional
    public void revoke(String rawToken, Long userId) {
        repository.findByTokenHashWithUser(SecureTokens.sha256Hex(rawToken))
                .filter(t -> t.getUser().getId().equals(userId))
                .ifPresent(t -> repository.revokeIfActive(t.getId()));
    }

    @Transactional
    public int revokeAll(Long userId) {
        return repository.revokeAllForUser(userId);
    }

    /** Housekeeping: purge tokens that expired more than a day ago. */
    @Scheduled(cron = "${shopsphere.jwt.cleanup-cron:0 30 3 * * *}")
    @Transactional
    public void purgeExpired() {
        int deleted = repository.deleteExpiredBefore(clock.instant().minus(Duration.ofDays(1)));
        if (deleted > 0) {
            log.info("Purged {} expired refresh tokens", deleted);
        }
    }
}
