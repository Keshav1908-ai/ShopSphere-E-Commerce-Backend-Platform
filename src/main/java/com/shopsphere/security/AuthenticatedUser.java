package com.shopsphere.security;

import com.shopsphere.entity.RoleName;

import java.security.Principal;
import java.util.Set;

/**
 * The authenticated caller, reconstructed from verified JWT claims. Controllers receive it via
 * {@code @AuthenticationPrincipal}; no database lookup is needed per request.
 */
public record AuthenticatedUser(Long id, String email, Set<String> roles) implements Principal {

    public AuthenticatedUser {
        roles = Set.copyOf(roles);
    }

    public boolean isAdmin() {
        return roles.contains(RoleName.ADMIN.name());
    }

    @Override
    public String getName() {
        return email;
    }
}
