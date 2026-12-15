package com.shopsphere.dto.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

public record LogoutRequest(
        @Schema(description = "Refresh token to revoke. If omitted, all refresh tokens of the user are revoked.")
        @Size(max = 200) String refreshToken) {
}
