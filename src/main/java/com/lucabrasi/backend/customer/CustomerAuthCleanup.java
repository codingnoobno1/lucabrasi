package com.lucabrasi.backend.customer;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
@EnableScheduling
public class CustomerAuthCleanup {
    private final JdbcTemplate jdbc;
    public CustomerAuthCleanup(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    @Scheduled(fixedDelay=3600000, initialDelay=3600000)
    public void cleanup() {
        var cutoff=Timestamp.from(Instant.now().minusSeconds(86400));
        jdbc.update("DELETE FROM customer_sessions WHERE expires_at<?",cutoff);
        jdbc.update("DELETE FROM customer_email_challenges WHERE expires_at<?",cutoff);
        jdbc.update("DELETE FROM customer_auth_limits WHERE window_start<?",cutoff);
    }
}
