package com.lucabrasi.backend.mobile;

import com.lucabrasi.backend.repository.AdminUserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bearer tokens for the partner and rider apps. Tokens are random, stored only as hashes, last 30 days
 * and stop working as soon as the login is deactivated (partner suspended or rider paused).
 */
@Service
public class MobileTokenService {
    public static final List<String> MOBILE_ROLES = List.of("ROLE_DELIVERY_PARTNER", "ROLE_BRAND_PARTNER");
    static final Duration LIFETIME = Duration.ofDays(30);
    static final int MAX_FAILURES = 5;
    static final Duration FAILURE_WINDOW = Duration.ofMinutes(15);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final AdminUserRepository users;
    private final PasswordEncoder passwords;
    private final Map<String, Failures> failures = new ConcurrentHashMap<>();

    public MobileTokenService(JdbcTemplate jdbc, AdminUserRepository users, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.users = users;
        this.passwords = passwords;
    }

    public record Session(String token, Instant expiresAt, String email, String role, String name) { }
    public record Principal(String email, String role) { }
    private record Failures(int count, Instant since) { }

    @Transactional
    public Session login(String email, String password, String deviceName) {
        String clean = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        Failures f = failures.get(clean);
        if (f != null && f.count() >= MAX_FAILURES && f.since().plus(FAILURE_WINDOW).isAfter(Instant.now())) {
            throw new MobileApiException(429, "Too many failed sign-ins. Try again in 15 minutes.");
        }
        var user = users.findByEmailIgnoreCase(clean)
                .filter(u -> Boolean.TRUE.equals(u.getActive()) && MOBILE_ROLES.contains(u.getRole()))
                .filter(u -> password != null && passwords.matches(password, u.getPasswordHash()));
        if (user.isEmpty()) {
            failures.merge(clean, new Failures(1, Instant.now()), (old, one) ->
                    old.since().plus(FAILURE_WINDOW).isBefore(Instant.now()) ? one : new Failures(old.count() + 1, old.since()));
            throw new MobileApiException(401, "Email or password is incorrect, or this login is not active.");
        }
        failures.remove(clean);
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        Instant expires = Instant.now().plus(LIFETIME);
        String device = deviceName == null || deviceName.isBlank() ? null : deviceName.strip().substring(0, Math.min(80, deviceName.strip().length()));
        jdbc.update("INSERT INTO mobile_tokens(token_hash,user_email,role,device_name,expires_at) VALUES(?,?,?,?,?)",
                hash(token), user.get().getEmail(), user.get().getRole(), device, Timestamp.from(expires));
        jdbc.update("DELETE FROM mobile_tokens WHERE expires_at < ?", Timestamp.from(Instant.now()));
        return new Session(token, expires, user.get().getEmail(), user.get().getRole(), user.get().getFullName());
    }

    /** Resolves a token to its login, or empty when unknown, expired or the login was deactivated. */
    @Transactional
    public Optional<Principal> authenticate(String token) {
        if (token == null || token.length() < 40 || token.length() > 64) return Optional.empty();
        var rows = jdbc.query("SELECT t.user_email,t.role,t.last_used_at FROM mobile_tokens t JOIN admin_users u ON lower(u.email)=lower(t.user_email) "
                        + "WHERE t.token_hash=? AND t.expires_at > ? AND u.active=TRUE AND u.role=t.role",
                (rs, n) -> new Object[]{rs.getString(1), rs.getString(2), rs.getTimestamp(3).toInstant()},
                hash(token), Timestamp.from(Instant.now()));
        if (rows.isEmpty()) return Optional.empty();
        Object[] row = rows.get(0);
        if (((Instant) row[2]).isBefore(Instant.now().minus(Duration.ofMinutes(5)))) {
            jdbc.update("UPDATE mobile_tokens SET last_used_at=? WHERE token_hash=?", Timestamp.from(Instant.now()), hash(token));
        }
        return Optional.of(new Principal((String) row[0], (String) row[1]));
    }

    @Transactional
    public void revoke(String token) {
        if (token != null) jdbc.update("DELETE FROM mobile_tokens WHERE token_hash=?", hash(token));
    }

    /** Signs every device out, for example after a password reset. */
    @Transactional
    public void revokeAll(String email) {
        jdbc.update("DELETE FROM mobile_tokens WHERE lower(user_email)=lower(?)", email);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
