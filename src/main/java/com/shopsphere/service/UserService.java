package com.shopsphere.service;

import com.shopsphere.dto.common.PageResponse;
import com.shopsphere.dto.user.ChangePasswordRequest;
import com.shopsphere.dto.user.UpdateProfileRequest;
import com.shopsphere.dto.user.UserResponse;
import com.shopsphere.entity.User;
import com.shopsphere.exception.AuthenticationFailedException;
import com.shopsphere.exception.BusinessRuleException;
import com.shopsphere.exception.ResourceNotFoundException;
import com.shopsphere.mapper.UserMapper;
import com.shopsphere.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                       RefreshTokenService refreshTokenService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.refreshTokenService = refreshTokenService;
    }

    @Transactional(readOnly = true)
    public UserResponse getProfile(Long userId) {
        return UserMapper.toResponse(findUser(userId));
    }

    @Transactional
    public UserResponse updateProfile(Long userId, UpdateProfileRequest request) {
        User user = findUser(userId);
        user.setFirstName(request.firstName().trim());
        user.setLastName(request.lastName().trim());
        user.setPhone(request.phone());
        return UserMapper.toResponse(user);
    }

    /** Changing the password signs the user out of every other session (all refresh tokens revoked). */
    @Transactional
    public void changePassword(Long userId, ChangePasswordRequest request) {
        User user = findUser(userId);
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new AuthenticationFailedException("Current password is incorrect");
        }
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new BusinessRuleException("New password must differ from the current password");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        refreshTokenService.revokeAll(userId);
        log.info("User {} changed password; refresh tokens revoked", userId);
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> listUsers(Pageable pageable) {
        return PageResponse.from(userRepository.findAll(pageable), UserMapper::toResponse);
    }

    /** Admin activation / deactivation. Deactivation revokes refresh tokens so sessions cannot be extended. */
    @Transactional
    public UserResponse setActive(Long targetUserId, boolean active, Long adminId) {
        if (targetUserId.equals(adminId) && !active) {
            throw new BusinessRuleException("Administrators cannot deactivate their own account");
        }
        User user = findUser(targetUserId);
        user.setActive(active);
        if (!active) {
            refreshTokenService.revokeAll(targetUserId);
        }
        log.info("Admin {} set user {} active={}", adminId, targetUserId, active);
        return UserMapper.toResponse(user);
    }

    private User findUser(Long userId) {
        return userRepository.findWithRolesById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId));
    }
}
