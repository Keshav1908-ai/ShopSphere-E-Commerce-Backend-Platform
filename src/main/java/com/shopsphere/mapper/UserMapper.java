package com.shopsphere.mapper;

import com.shopsphere.dto.user.UserResponse;
import com.shopsphere.entity.User;

import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

public final class UserMapper {

    private UserMapper() {
    }

    public static UserResponse toResponse(User user) {
        Set<String> roles = user.getRoles().stream()
                .map(r -> r.getName().name())
                .collect(Collectors.toCollection(TreeSet::new));
        return new UserResponse(user.getId(), user.getEmail(), user.getFirstName(), user.getLastName(),
                user.getPhone(), user.isActive(), roles, user.getCreatedAt());
    }
}
