package com.lucabrasi.backend.config;

import com.lucabrasi.backend.domain.AdminUser;
import com.lucabrasi.backend.repository.AdminUserRepository;
import java.util.Arrays;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);
    private static final String DEFAULT_DEV_PLACEHOLDER = "ChangeMe@LucaBrasi2026!";

    private final AdminUserRepository adminUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final AppProperties properties;
    private final Environment environment;

    public AdminBootstrapRunner(
            AdminUserRepository adminUserRepository,
            PasswordEncoder passwordEncoder,
            AppProperties properties,
            Environment environment) {
        this.adminUserRepository = adminUserRepository;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean isProd = Arrays.stream(environment.getActiveProfiles()).anyMatch("prod"::equalsIgnoreCase);
        String rawPassword = properties.getAdmin().getBootstrapPassword();
        if (isProd && (rawPassword == null || rawPassword.length() < 12 || DEFAULT_DEV_PLACEHOLDER.equals(rawPassword))) {
            throw new IllegalStateException(
                    "Production startup blocked: set a strong APP_ADMIN_PASSWORD (>= 12 chars, non-default) before launching with SPRING_PROFILES_ACTIVE=prod.");
        }

        String email = properties.getAdmin().getBootstrapEmail().trim().toLowerCase();
        if (adminUserRepository.findByEmailIgnoreCase(email).isEmpty()) {
            AdminUser user = new AdminUser();
            user.setEmail(email);
            user.setFullName(properties.getAdmin().getBootstrapName());
            user.setPasswordHash(passwordEncoder.encode(rawPassword));
            user.setRole("ROLE_ADMIN");
            user.setActive(true);
            adminUserRepository.save(user);
            log.info("Bootstrapped initial Luca Brasi admin user: {}", email);
        }
    }
}
