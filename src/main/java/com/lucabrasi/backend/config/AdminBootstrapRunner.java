package com.lucabrasi.backend.config;

import com.lucabrasi.backend.domain.AdminUser;
import com.lucabrasi.backend.repository.AdminUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);

    private final AdminUserRepository adminUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final AppProperties properties;

    public AdminBootstrapRunner(
            AdminUserRepository adminUserRepository,
            PasswordEncoder passwordEncoder,
            AppProperties properties) {
        this.adminUserRepository = adminUserRepository;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        String email = properties.getAdmin().getBootstrapEmail().trim().toLowerCase();
        if (adminUserRepository.findByEmailIgnoreCase(email).isEmpty()) {
            AdminUser user = new AdminUser();
            user.setEmail(email);
            user.setFullName(properties.getAdmin().getBootstrapName());
            user.setPasswordHash(passwordEncoder.encode(properties.getAdmin().getBootstrapPassword()));
            user.setRole("ROLE_ADMIN");
            user.setActive(true);
            adminUserRepository.save(user);
            log.info("Bootstrapped initial Luca Brasi admin user: {}", email);
        }
    }
}
