package com.shopsphere.dto.auth;

import com.shopsphere.dto.user.UserResponse;
import io.swagger.v3.oas.annotations.media.Schema;

public record AuthResponse(
        @Schema(description = "Short-lived JWT access token") String accessToken,
        @Schema(description = "Opaque, single-use refresh token") String refreshToken,
        @Schema(example = "Bearer") String tokenType,
        @Schema(description = "Access token lifetime in seconds", example = "900") long expiresIn,
        UserResponse user) {
}
