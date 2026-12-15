package com.shopsphere.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.shopsphere.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AuthIT extends AbstractIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void registerHashesPasswordCreatesCartAndReturnsTokens() {
        JsonNode auth = registerCustomer();
        assertThat(auth.path("accessToken").asText()).isNotBlank();
        assertThat(auth.path("refreshToken").asText()).isNotBlank();
        assertThat(auth.path("tokenType").asText()).isEqualTo("Bearer");
        assertThat(auth.path("user").path("roles").get(0).asText()).isEqualTo("CUSTOMER");

        long userId = auth.path("user").path("id").asLong();
        String hash = jdbc.queryForObject("select password_hash from users where id = ?", String.class, userId);
        assertThat(hash).startsWith("$2").isNotEqualTo(PASSWORD);
        assertThat(jdbc.queryForObject("select count(*) from carts where user_id = ?", Integer.class, userId)).isEqualTo(1);
        // refresh tokens are stored hashed, never raw
        assertThat(jdbc.queryForObject("select count(*) from refresh_tokens where token_hash = ?", Integer.class,
                auth.path("refreshToken").asText())).isZero();
    }

    @Test
    void duplicateEmailIsRejectedCaseInsensitively() {
        JsonNode auth = registerCustomer();
        String email = auth.path("user").path("email").asText().toUpperCase();
        Resp r = post("/api/auth/register", Map.of("email", email, "password", PASSWORD,
                "firstName", "A", "lastName", "B"), null);
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.errorCode()).isEqualTo("DUPLICATE_RESOURCE");
    }

    @Test
    void invalidRegistrationReturnsFieldErrors() {
        Resp r = post("/api/auth/register", Map.of("email", "not-an-email", "password", "weak",
                "firstName", "", "lastName", "B"), null);
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.data().path("fieldErrors").has("email")).isTrue();
        assertThat(r.data().path("fieldErrors").has("password")).isTrue();
        assertThat(r.data().path("fieldErrors").has("firstName")).isTrue();
    }

    @Test
    void loginWithWrongPasswordOrUnknownEmailReturns401() {
        String email = registerCustomer().path("user").path("email").asText();
        assertThat(post("/api/auth/login", Map.of("email", email, "password", "Wrong!Passw0rd"), null).status()).isEqualTo(401);
        assertThat(post("/api/auth/login", Map.of("email", "nobody@example.com", "password", PASSWORD), null).status()).isEqualTo(401);
        assertThat(post("/api/auth/login", Map.of("email", email, "password", PASSWORD), null).status()).isEqualTo(200);
    }

    @Test
    void protectedEndpointsRequireValidToken() {
        assertThat(get("/api/users/profile", null).status()).isEqualTo(401);
        Resp bad = get("/api/users/profile", "not.a.jwt");
        assertThat(bad.status()).isEqualTo(401);
        assertThat(bad.body().path("message").asText()).isEqualTo("Invalid token");

        JsonNode auth = registerCustomer();
        Resp ok = get("/api/users/profile", auth.path("accessToken").asText());
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.data().path("email").asText()).isEqualTo(auth.path("user").path("email").asText());
    }

    @Test
    void customersCannotUseAdminEndpoints() {
        String token = customerToken();
        assertThat(post("/api/categories", Map.of("name", unique("X")), token).status()).isEqualTo(403);
        assertThat(get("/api/admin/users", token).status()).isEqualTo(403);
        assertThat(get("/api/admin/users", adminToken()).status()).isEqualTo(200);
    }

    @Test
    void refreshTokensRotateAndReuseRevokesAllSessions() {
        JsonNode auth = registerCustomer();
        String first = auth.path("refreshToken").asText();

        Resp refreshed = post("/api/auth/refresh", Map.of("refreshToken", first), null);
        assertThat(refreshed.status()).isEqualTo(200);
        String second = refreshed.data().path("refreshToken").asText();
        assertThat(second).isNotEqualTo(first);

        // Re-using the consumed token is treated as theft: rejected, and the new token is revoked too.
        Resp reuse = post("/api/auth/refresh", Map.of("refreshToken", first), null);
        assertThat(reuse.status()).isEqualTo(401);
        assertThat(post("/api/auth/refresh", Map.of("refreshToken", second), null).status()).isEqualTo(401);
    }

    @Test
    void logoutRevokesAccessTokenImmediatelyAndRefreshToken() {
        JsonNode auth = registerCustomer();
        String access = auth.path("accessToken").asText();
        String refresh = auth.path("refreshToken").asText();

        assertThat(post("/api/auth/logout", Map.of("refreshToken", refresh), access).status()).isEqualTo(200);

        Resp afterLogout = get("/api/users/profile", access);
        assertThat(afterLogout.status()).isEqualTo(401);
        assertThat(afterLogout.body().path("message").asText()).isEqualTo("Token has been revoked");
        assertThat(post("/api/auth/refresh", Map.of("refreshToken", refresh), null).status()).isEqualTo(401);
    }

    @Test
    void profileUpdateAndPasswordChange() {
        JsonNode auth = registerCustomer();
        String token = auth.path("accessToken").asText();
        String email = auth.path("user").path("email").asText();

        Resp updated = put("/api/users/profile", Map.of("firstName", "Jane", "lastName", "Smith", "phone", "+14155550199"), token);
        assertThat(updated.status()).isEqualTo(200);
        assertThat(updated.data().path("firstName").asText()).isEqualTo("Jane");

        assertThat(put("/api/users/change-password",
                Map.of("currentPassword", "Wrong!Passw0rd", "newPassword", "N3w!Password"), token).status()).isEqualTo(401);
        assertThat(put("/api/users/change-password",
                Map.of("currentPassword", PASSWORD, "newPassword", "N3w!Password"), token).status()).isEqualTo(200);

        assertThat(post("/api/auth/login", Map.of("email", email, "password", PASSWORD), null).status()).isEqualTo(401);
        assertThat(post("/api/auth/login", Map.of("email", email, "password", "N3w!Password"), null).status()).isEqualTo(200);
        // old refresh token was revoked by the password change
        assertThat(post("/api/auth/refresh", Map.of("refreshToken", auth.path("refreshToken").asText()), null).status())
                .isEqualTo(401);
    }

    @Test
    void deactivatedAccountsCannotLogIn() {
        JsonNode auth = registerCustomer();
        long userId = auth.path("user").path("id").asLong();
        String email = auth.path("user").path("email").asText();
        String admin = adminToken();

        assertThat(put("/api/admin/users/" + userId + "/status", Map.of("active", false), admin).status()).isEqualTo(200);
        Resp login = post("/api/auth/login", Map.of("email", email, "password", PASSWORD), null);
        assertThat(login.status()).isEqualTo(403);
        assertThat(login.errorCode()).isEqualTo("ACCOUNT_DISABLED");

        assertThat(put("/api/admin/users/" + userId + "/status", Map.of("active", true), admin).status()).isEqualTo(200);
        assertThat(post("/api/auth/login", Map.of("email", email, "password", PASSWORD), null).status()).isEqualTo(200);
    }
}
