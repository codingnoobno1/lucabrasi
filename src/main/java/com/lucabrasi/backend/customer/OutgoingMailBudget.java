package com.lucabrasi.backend.customer;

import java.sql.Timestamp;
import java.time.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** A single rolling budget covers OTP, delivery and studio mail across application instances. */
@Service
public class OutgoingMailBudget {

    private final JdbcTemplate jdbc;
    private final CustomerAuthProperties properties;

    public OutgoingMailBudget(
        JdbcTemplate jdbc,
        CustomerAuthProperties properties
    ) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean acquire(boolean authentication) {
        jdbc.queryForObject(
            "SELECT id FROM mail_budget_guard WHERE id=1 FOR UPDATE",
            Integer.class
        );
        Instant now = Instant.now();
        int hourly = properties.getMaxEmailsPerHour();
        Integer hour = jdbc.queryForObject(
            "SELECT COUNT(*) FROM mail_send_attempts WHERE attempted_at > ?",
            Integer.class,
            Timestamp.from(now.minusSeconds(3600))
        );
        Integer minute = jdbc.queryForObject(
            "SELECT COUNT(*) FROM mail_send_attempts WHERE attempted_at > ?",
            Integer.class,
            Timestamp.from(now.minusSeconds(60))
        );
        Integer operational = jdbc.queryForObject(
            "SELECT COUNT(*) FROM mail_send_attempts WHERE attempted_at > ? AND authentication_mail=FALSE",
            Integer.class,
            Timestamp.from(now.minusSeconds(3600))
        );
        if (
            hour >= hourly ||
            minute >= 5 ||
            (!authentication &&
                (operational >= Math.max(0, hourly - 2) || minute >= 4))
        ) return false;
        jdbc.update(
            "INSERT INTO mail_send_attempts(attempted_at,authentication_mail) VALUES(?,?)",
            Timestamp.from(now),
            authentication
        );
        jdbc.update(
            "DELETE FROM mail_send_attempts WHERE attempted_at < ?",
            Timestamp.from(now.minusSeconds(7200))
        );
        return true;
    }
}
