package com.shopsphere.config;

import com.shopsphere.entity.RoleName;
import com.shopsphere.repository.UserRepository;
import com.shopsphere.service.AuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Creates the initial administrator from ADMIN_EMAIL / ADMIN_PASSWORD if it does not exist.
 * No administrator credentials are stored in source code or migrations.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final AppProperties properties;
    private final UserRepository userRepository;
    private final AuthService authService;

    public AdminBootstrap(AppProperties properties, UserRepository userRepository, AuthService authService) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.authService = authService;
    }

    @Override
    public void run(ApplicationArguments args) {
        AppProperties.Admin admin = properties.admin();
        if (admin == null || isBlank(admin.email()) || isBlank(admin.password())) {
            log.info("ADMIN_EMAIL / ADMIN_PASSWORD not set - skipping administrator bootstrap");
            return;
        }
        String email = admin.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmail(email)) {
            return;
        }
        authService.createUser(email, admin.password(), "System", "Administrator", null, RoleName.ADMIN);
        log.info("Bootstrap administrator account created for {}", email);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
