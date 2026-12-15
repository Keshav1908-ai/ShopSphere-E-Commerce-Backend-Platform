package com.shopsphere.entity;

public enum RoleName {
    CUSTOMER,
    ADMIN;

    /** Spring Security authority string, e.g. {@code ROLE_ADMIN}. */
    public String authority() {
        return "ROLE_" + name();
    }
}
