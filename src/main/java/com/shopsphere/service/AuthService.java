package com.shopsphere.service;

import com.shopsphere.dto.auth.AuthResponse;
import com.shopsphere.dto.auth.LoginRequest;
import com.shopsphere.dto.auth.RegisterRequest;
import com.shopsphere.entity.Cart;
import com.shopsphere.entity.RoleName;
import com.shopsphere.entity.User;
import com.shopsphere.exception.AccountDisabledException;
import com.shopsphere.exception.AuthenticationFailedException;
import com.shopsphere.exception.DuplicateResourceException;
import com.shopsphere.mapper.UserMapper;
import com.shopsphere.repository.CartRepository;
import com.shopsphere.repository.RoleRepository;
import com.shopsphere.repository.UserRepository;
import com.shopsphere.security.JwtService;
import com.shopsphere.security.TokenDenylistService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final String TOKEN_TYPE = "Bearer";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final CartRepository cartRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final TokenDenylistService denylistService;
    /** Hash compared against when the e-mail is unknown, so response time does not reveal which accounts exist. */
    private final String dummyHash;

    public AuthService(UserRepository userRepository, RoleRepository roleRepository, CartRepository cartRepository,
                       PasswordEncoder passwordEncoder, JwtService jwtService, RefreshTokenService refreshTokenService,
                       TokenDenylistService denylistService) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.cartRepository = cartRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.denylistService = denylistService;
        this.dummyHash = passwordEncoder.encode("dummy-password-for-timing-equalisation");
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String email = normalizeEmail(request.email());
        if (userRepository.existsByEmail(email)) {
            throw new DuplicateResourceException("An account with this email already exists");
        }
        User user = createUser(email, request.password(), request.firstName().trim(), request.lastName().trim(),
                request.phone(), RoleName.CUSTOMER);
        log.info("Registered customer {}", user.getId());
        return issueTokens(user);
    }

    /** Creates a user with the given role and an empty cart. Shared by registration and admin bootstrap. */
    @Transactional
    public User createUser(String email, String rawPassword, String firstName, String lastName, String phone,
                           RoleName roleName) {
        User user = new User();
        user.setEmail(normalizeEmail(email));
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setFirstName(firstName);
        user.setLastName(lastName);
        user.setPhone(phone);
        user.getRoles().add(roleRepository.findByName(roleName)
                .orElseThrow(() -> new IllegalStateException("Role " + roleName + " missing - check migrations")));
        userRepository.save(user);
        cartRepository.save(new Cart(user));
        return user;
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        Optional<User> found = userRepository.findByEmail(normalizeEmail(request.email()));
        String hash = found.map(User::getPasswordHash).orElse(dummyHash);
        boolean passwordMatches = passwordEncoder.matches(request.password(), hash);
        if (found.isEmpty() || !passwordMatches) {
            throw new AuthenticationFailedException("Invalid email or password");
        }
        User user = found.get();
        if (!user.isActive()) {
            throw new AccountDisabledException();
        }
        return issueTokens(user);
    }

    @Transactional(noRollbackFor = {AuthenticationFailedException.class, AccountDisabledException.class})
    public AuthResponse refresh(String rawRefreshToken) {
        User user = refreshTokenService.consume(rawRefreshToken);
        return issueTokens(user);
    }

    /**
     * Revokes the given refresh token (or all of the user's refresh tokens when none is given)
     * and deny-lists the current access token until it expires.
     */
    @Transactional
    public void logout(Long userId, String accessTokenId, Instant accessTokenExpiry, String rawRefreshToken) {
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            refreshTokenService.revoke(rawRefreshToken, userId);
        } else {
            refreshTokenService.revokeAll(userId);
        }
        denylistService.revoke(accessTokenId, accessTokenExpiry);
    }

    private AuthResponse issueTokens(User user) {
        String accessToken = jwtService.generateAccessToken(user);
        String refreshToken = refreshTokenService.issue(user);
        return new AuthResponse(accessToken, refreshToken, TOKEN_TYPE, jwtService.accessTokenTtlSeconds(),
                UserMapper.toResponse(user));
    }

    static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
