package com.lucabrasi.backend.customer;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class CustomerAccountService {
    public static final String COOKIE = "__Host-lbi_customer";
    public static final Duration SESSION_LIFETIME = Duration.ofDays(7);
    private final JdbcTemplate jdbc;
    private final CustomerAuthProperties properties;
    private final CustomerAuthCrypto crypto;
    private final CustomerAuthLimits limits;
    private final CustomerMailService mail;
    private final org.springframework.transaction.support.TransactionTemplate transactions;
    public CustomerAccountService(JdbcTemplate jdbc, CustomerAuthProperties properties, CustomerAuthCrypto crypto,
                                  CustomerAuthLimits limits, CustomerMailService mail,
                                  org.springframework.transaction.PlatformTransactionManager transactionManager) {
        this.jdbc=jdbc; this.properties=properties; this.crypto=crypto; this.limits=limits; this.mail=mail;
        this.transactions=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
    }
    @PostConstruct
    void validateConfiguration() {
        if (properties.isEnabled() && (properties.getOtpSecret().length() < 32
                || properties.getSmtpUsername().isBlank() || properties.getSmtpPassword().isBlank()
                || properties.getFromAddress().isBlank() || properties.getMaxEmailsPerHour() < 1))
            throw new IllegalStateException("Customer accounts require an OTP key and SMTP configuration");
    }
    public boolean enabled() { return properties.isEnabled(); }
    private void requireEnabled() {
        if (!enabled()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Customer accounts are temporarily unavailable.");
    }
    public static String normalizeEmail(String email) { return email.trim().toLowerCase(Locale.ROOT); }
    public record Profile(long id, String email, String fullName) {}
    public record Challenge(String challengeId, int expiresInSeconds, int resendAfterSeconds) {}
    public record Login(Profile profile, String token) {}
    private record CodeRow(String email, String name, String hash, int attempts, Instant expiry, boolean consumed) {}

    public Challenge requestCode(String email, String fullName, boolean register, String ip) {
        requireEnabled();
        email=normalizeEmail(email);
        if (register && (fullName == null || fullName.trim().isEmpty()))
            throw new IllegalArgumentException("Enter your full name to create an account.");
        if (!limits.allowSend(email, ip))
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Please wait before requesting another code.");
        String normalized = email;
        return transactions.execute(status -> storeAndSendCode(normalized, fullName, register));
    }
    private Challenge storeAndSendCode(String email, String fullName, boolean register) {
        String id=UUID.randomUUID().toString(), code=crypto.code();
        Instant now=Instant.now();
        // A resend invalidates every older code for this email.
        jdbc.update("UPDATE customer_email_challenges SET consumed_at=? WHERE email=? AND consumed_at IS NULL", Timestamp.from(now), email);
        jdbc.update("INSERT INTO customer_email_challenges(id,email,full_name,code_hash,attempts,created_at,expires_at) VALUES(?,?,?,?,0,?,?)",
                id,email,register?fullName.trim():null,crypto.digest("otp:"+id+":"+code),Timestamp.from(now),Timestamp.from(now.plusSeconds(600)));
        mail.sendCode(email,code);
        return new Challenge(id,600,60);
    }

    public Optional<Login> verify(String challengeId, String code, String ip, String previousToken) {
        requireEnabled();
        if (!limits.allowVerify(ip))
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many attempts. Please try later.");
        return transactions.execute(status -> verifyStoredCode(challengeId, code, previousToken));
    }
    private Optional<Login> verifyStoredCode(String challengeId, String code, String previousToken) {
        var rows=jdbc.query("SELECT email,full_name,code_hash,attempts,expires_at,consumed_at FROM customer_email_challenges WHERE id=? FOR UPDATE",
                (rs,n)->new CodeRow(rs.getString(1),rs.getString(2),rs.getString(3),rs.getInt(4),rs.getTimestamp(5).toInstant(),rs.getTimestamp(6)!=null),challengeId);
        if(rows.isEmpty()) return Optional.empty();
        var row=rows.getFirst(); Instant now=Instant.now();
        if(row.consumed() || row.attempts()>=5 || !row.expiry().isAfter(now)) return Optional.empty();
        jdbc.update("UPDATE customer_email_challenges SET attempts=attempts+1 WHERE id=?",challengeId);
        if(!crypto.matches(row.hash(),crypto.digest("otp:"+challengeId+":"+code))) return Optional.empty();
        jdbc.update("UPDATE customer_email_challenges SET consumed_at=? WHERE id=?",Timestamp.from(now),challengeId);
        var account=findByEmail(row.email());
        if(account.isEmpty()) {
            if(row.name()==null || row.name().isBlank()) return Optional.empty();
            jdbc.update("INSERT INTO customer_accounts(email,full_name,email_verified_at,created_at) VALUES(?,?,?,?) ON CONFLICT DO NOTHING",
                    row.email(),row.name(),Timestamp.from(now),Timestamp.from(now));
            account=findByEmail(row.email());
        }
        if(previousToken!=null) revoke(previousToken);
        String token=crypto.token();
        jdbc.update("INSERT INTO customer_sessions(token_hash,customer_id,created_at,expires_at) VALUES(?,?,?,?)",
                crypto.digest("session:"+token),account.orElseThrow().id(),Timestamp.from(now),Timestamp.from(now.plus(SESSION_LIFETIME)));
        // Bound active sessions per account; newest five survive.
        jdbc.update("DELETE FROM customer_sessions WHERE customer_id=? AND token_hash NOT IN (SELECT token_hash FROM customer_sessions WHERE customer_id=? ORDER BY created_at DESC LIMIT 5)",
                account.orElseThrow().id(),account.orElseThrow().id());
        return Optional.of(new Login(account.orElseThrow(),token));
    }
    private Optional<Profile> findByEmail(String email) {
        return jdbc.query("SELECT id,email,full_name FROM customer_accounts WHERE email=?",
                (rs,n)->new Profile(rs.getLong(1),rs.getString(2),rs.getString(3)),email).stream().findFirst();
    }
    @Transactional(readOnly=true)
    public Optional<Profile> authenticate(String token) {
        if(!enabled() || token==null || !token.matches("[A-Za-z0-9_-]{43}")) return Optional.empty();
        return jdbc.query("SELECT a.id,a.email,a.full_name FROM customer_sessions s JOIN customer_accounts a ON a.id=s.customer_id WHERE s.token_hash=? AND s.expires_at>?",
                (rs,n)->new Profile(rs.getLong(1),rs.getString(2),rs.getString(3)),
                crypto.digest("session:"+token),Timestamp.from(Instant.now())).stream().findFirst();
    }
    public Optional<Profile> authenticate(HttpServletRequest request) { return authenticate(tokenFrom(request)); }
    @Transactional
    public void revoke(String token) {
        if(enabled() && token!=null) jdbc.update("DELETE FROM customer_sessions WHERE token_hash=?",crypto.digest("session:"+token));
    }
    public static String tokenFrom(HttpServletRequest request) {
        if(request.getCookies()!=null) for(Cookie c:request.getCookies()) if(COOKIE.equals(c.getName())) return c.getValue();
        return null;
    }
    public record AccountOrder(String orderCode, Instant createdAt, String paymentStatus, String fulfillmentStatus, long totalRupees) {}
    @Transactional(readOnly=true)
    public List<AccountOrder> orders(long customerId, int page) {
        return jdbc.query("SELECT order_code,created_at,payment_status,fulfillment_status,total_paise FROM customer_orders WHERE customer_account_id=? ORDER BY created_at DESC,id DESC LIMIT 20 OFFSET ?",
                (rs,n)->new AccountOrder(rs.getString(1),rs.getTimestamp(2).toInstant(),rs.getString(3),rs.getString(4),rs.getLong(5)/100),customerId,Math.min(10000,Math.max(0,page))*20);
    }
}
