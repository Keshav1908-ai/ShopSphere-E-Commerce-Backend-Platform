package com.shopsphere.dto.user;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateProfileRequest(
        @Schema(example = "Jane") @NotBlank @Size(max = 100) String firstName,
        @Schema(example = "Smith") @NotBlank @Size(max = 100) String lastName,
        @Schema(example = "+14155550199")
        @Pattern(regexp = "^\\+?[0-9 ()-]{7,20}$", message = "must be a valid phone number")
        String phone) {
}
