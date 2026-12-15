package com.shopsphere.dto.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @Schema(example = "jane.doe@example.com") @NotBlank @Email String email,
        @Schema(example = "Str0ng!Passw0rd") @NotBlank @Size(max = 72) String password) {
}
