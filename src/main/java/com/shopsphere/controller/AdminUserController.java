package com.shopsphere.controller;

import com.shopsphere.config.OpenApiConfig;
import com.shopsphere.dto.common.ApiResponse;
import com.shopsphere.dto.common.PageResponse;
import com.shopsphere.dto.user.UpdateUserStatusRequest;
import com.shopsphere.dto.user.UserResponse;
import com.shopsphere.security.AuthenticatedUser;
import com.shopsphere.service.UserService;
import com.shopsphere.util.PageRequests;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/users")
@Tag(name = "Admin - Users")
@SecurityRequirement(name = OpenApiConfig.BEARER_SCHEME)
public class AdminUserController {

    private final UserService userService;

    public AdminUserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    @Operation(summary = "List all users (paginated)")
    public ApiResponse<PageResponse<UserResponse>> listUsers(@RequestParam(defaultValue = "0") int page,
                                                             @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok("Users retrieved successfully",
                userService.listUsers(PageRequests.of(page, size, Sort.by("id"))));
    }

    @PutMapping("/{userId}/status")
    @Operation(summary = "Activate or deactivate an account",
            description = "Deactivation blocks login and revokes all refresh tokens.")
    public ApiResponse<UserResponse> setStatus(@PathVariable Long userId,
                                               @Valid @RequestBody UpdateUserStatusRequest request,
                                               @AuthenticationPrincipal AuthenticatedUser admin) {
        UserResponse user = userService.setActive(userId, request.active(), admin.id());
        return ApiResponse.ok(request.active() ? "Account activated" : "Account deactivated", user);
    }
}
