package com.shopsphere.unit;

import com.shopsphere.dto.auth.AuthResponse;
import com.shopsphere.dto.auth.LoginRequest;
import com.shopsphere.dto.auth.RegisterRequest;
import com.shopsphere.entity.Cart;
import com.shopsphere.entity.Role;
import com.shopsphere.entity.RoleName;
import com.shopsphere.entity.User;
import com.shopsphere.exception.AccountDisabledException;
import com.shopsphere.exception.AuthenticationFailedException;
import com.shopsphere.exception.DuplicateResourceException;
import com.shopsphere.repository.CartRepository;
import com.shopsphere.repository.RoleRepository;
import com.shopsphere.repository.UserRepository;
import com.shopsphere.security.JwtService;
import com.shopsphere.security.TokenDenylistService;
import com.shopsphere.service.AuthService;
import com.shopsphere.service.RefreshTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    UserRepository userRepository;
    @Mock
    RoleRepository roleRepository;
    @Mock
    CartRepository cartRepository;
    @Mock
    JwtService jwtService;
    @Mock
    RefreshTokenService refreshTokenService;
    @Mock
    TokenDenylistService denylistService;

    final PasswordEncoder encoder = new BCryptPasswordEncoder(4); // low cost keeps unit tests fast
    AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, roleRepository, cartRepository, encoder, jwtService,
                refreshTokenService, denylistService);
        lenient().when(jwtService.generateAccessToken(any())).thenReturn("access");
        lenient().when(jwtService.accessTokenTtlSeconds()).thenReturn(900L);
        lenient().when(refreshTokenService.issue(any())).thenReturn("refresh");
    }

    @Test
    void registerNormalisesEmailHashesPasswordAndCreatesCart() {
        when(userRepository.existsByEmail("jane@example.com")).thenReturn(false);
        when(roleRepository.findByName(RoleName.CUSTOMER)).thenReturn(Optional.of(new Role(RoleName.CUSTOMER)));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(1L);
            return u;
        });

        AuthResponse response = authService.register(
                new RegisterRequest("  Jane@Example.COM ", "Str0ng!Passw0rd", "Jane", "Doe", null));

        ArgumentCaptor<User> user = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(user.capture());
        assertThat(user.getValue().getEmail()).isEqualTo("jane@example.com");
        assertThat(user.getValue().getPasswordHash()).isNotEqualTo("Str0ng!Passw0rd");
        assertThat(encoder.matches("Str0ng!Passw0rd", user.getValue().getPasswordHash())).isTrue();
        assertThat(user.getValue().hasRole(RoleName.CUSTOMER)).isTrue();
        verify(cartRepository).save(any(Cart.class));
        assertThat(response.accessToken()).isEqualTo("access");
        assertThat(response.refreshToken()).isEqualTo("refresh");
        assertThat(response.user().roles()).containsExactly("CUSTOMER");
    }

    @Test
    void registerRejectsDuplicateEmail() {
        when(userRepository.existsByEmail("jane@example.com")).thenReturn(true);
        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("jane@example.com", "Str0ng!Passw0rd", "Jane", "Doe", null)))
                .isInstanceOf(DuplicateResourceException.class);
        verify(userRepository, never()).save(any());
    }

    @Test
    void loginFailsUniformlyForUnknownEmailAndWrongPassword() {
        User user = Fixtures.user(1);
        user.setPasswordHash(encoder.encode("Str0ng!Passw0rd"));
        when(userRepository.findByEmail("user1@example.com")).thenReturn(Optional.of(user));
        when(userRepository.findByEmail("ghost@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.login(new LoginRequest("user1@example.com", "nope")))
                .isInstanceOf(AuthenticationFailedException.class).hasMessage("Invalid email or password");
        assertThatThrownBy(() -> authService.login(new LoginRequest("ghost@example.com", "Str0ng!Passw0rd")))
                .isInstanceOf(AuthenticationFailedException.class).hasMessage("Invalid email or password");
        assertThat(authService.login(new LoginRequest("USER1@example.com", "Str0ng!Passw0rd")).accessToken()).isEqualTo("access");
    }

    @Test
    void deactivatedUsersCannotLogIn() {
        User user = Fixtures.user(1);
        user.setPasswordHash(encoder.encode("Str0ng!Passw0rd"));
        user.setActive(false);
        when(userRepository.findByEmail("user1@example.com")).thenReturn(Optional.of(user));
        assertThatThrownBy(() -> authService.login(new LoginRequest("user1@example.com", "Str0ng!Passw0rd")))
                .isInstanceOf(AccountDisabledException.class);
    }

    @Test
    void logoutRevokesRefreshTokenAndDenylistsAccessToken() {
        Instant exp = Instant.now().plusSeconds(600);
        authService.logout(1L, "jti-1", exp, "raw-refresh");
        verify(refreshTokenService).revoke("raw-refresh", 1L);
        verify(denylistService).revoke("jti-1", exp);

        authService.logout(1L, "jti-2", exp, null);
        verify(refreshTokenService).revokeAll(1L);
    }
}
