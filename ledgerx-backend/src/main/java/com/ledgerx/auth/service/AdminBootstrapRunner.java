package com.ledgerx.auth.service;

import com.ledgerx.common.security.AuthProperties;
import com.ledgerx.user.entity.UserRole;
import com.ledgerx.user.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Env-driven opt-in admin bootstrap (never hardcodes passwords, never allows self-registration).
 */
@Component
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);

    private final AuthProperties authProperties;
    private final UserService userService;
    private final PasswordEncoder passwordEncoder;

    public AdminBootstrapRunner(
            AuthProperties authProperties,
            UserService userService,
            PasswordEncoder passwordEncoder
    ) {
        this.authProperties = authProperties;
        this.userService = userService;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        AuthProperties.AdminBootstrap cfg = authProperties.adminBootstrap();
        if (cfg == null || !cfg.enabled()) {
            return;
        }
        if (isBlank(cfg.email()) || isBlank(cfg.mobileNumber()) || isBlank(cfg.password())) {
            throw new IllegalStateException("Admin bootstrap is enabled, but required environment variables are missing.");
        }
        if (userService.findByEmail(cfg.email()).isPresent()) {
            return;
        }
        userService.createUser(
                isBlank(cfg.fullName()) ? "LedgerX Admin" : cfg.fullName(),
                cfg.email(),
                cfg.mobileNumber(),
                passwordEncoder.encode(cfg.password()),
                UserRole.ADMIN
        );
        log.info("Bootstrapped initial ADMIN account from environment configuration.");
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
