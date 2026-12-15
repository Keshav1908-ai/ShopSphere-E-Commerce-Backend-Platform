package com.shopsphere.controller;

import com.shopsphere.config.OpenApiConfig;
import com.shopsphere.dto.common.ApiResponse;
import com.shopsphere.dto.user.ChangePasswordRequest;
import com.shopsphere.dto.user.UpdateProfileRequest;
import com.shopsphere.dto.user.UserResponse;
import com.shopsphere.security.AuthenticatedUser;
import com.shopsphere.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
@Tag(name = "Users")
@SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/profile")
    @Operation(summary = "Get the signed-in user's profile")
    public ApiResponse<UserResponse> getProfile(@AuthenticationPrincipal AuthenticatedUser user) {
        return ApiResponse.ok("Profile retrieved successfully", userService.getProfile(user.id()));
    }

    @PutMapping("/profile")
    @Operation(summary = "Update name and phone number")
    public ApiResponse<UserResponse> updateProfile(@AuthenticationPrincipal AuthenticatedUser user,
                                                   @Valid @RequestBody UpdateProfileRequest request) {
        return ApiResponse.ok("Profile updated successfully", userService.updateProfile(user.id(), request));
    }

    @PutMapping("/change-password")
    @Operation(summary = "Change password", description = "Signs out all other sessions (refresh tokens revoked).")
    public ApiResponse<Void> changePassword(@AuthenticationPrincipal AuthenticatedUser user,
                                            @Valid @RequestBody ChangePasswordRequest request) {
        userService.changePassword(user.id(), request);
        return ApiResponse.ok("Password changed successfully");
    }
}
