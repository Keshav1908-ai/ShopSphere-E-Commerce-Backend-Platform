package com.shopsphere.dto.auth;

import com.shopsphere.validation.StrongPassword;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @Schema(example = "jane.doe@example.com")
        @NotBlank @Email @Size(max = 255) String email,

        @Schema(example = "Str0ng!Passw0rd", description = "8-72 chars, upper, lower, digit and special character")
        @NotBlank @StrongPassword String password,

        @Schema(example = "Jane")
        @NotBlank @Size(max = 100) String firstName,

        @Schema(example = "Doe")
        @NotBlank @Size(max = 100) String lastName,

        @Schema(example = "+14155550123")
        @Pattern(regexp = "^\\+?[0-9 ()-]{7,20}$", message = "must be a valid phone number")
        String phone) {
}
