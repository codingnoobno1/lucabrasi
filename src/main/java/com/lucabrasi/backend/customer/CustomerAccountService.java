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
    private final org.springframework.security.crypto.password.PasswordEncoder passwords;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    private final jakarta.validation.Validator validator;
    private final String dummyPasswordHash;
    private final org.springframework.transaction.support.TransactionTemplate transactions;
    public CustomerAccountService(JdbcTemplate jdbc, CustomerAuthProperties properties, CustomerAuthCrypto crypto,
                                  CustomerAuthLimits limits, CustomerMailService mail,
                                  org.springframework.security.crypto.password.PasswordEncoder passwords,
                                  com.fasterxml.jackson.databind.ObjectMapper json, jakarta.validation.Validator validator,
                                  org.springframework.transaction.PlatformTransactionManager transactionManager) {
        this.jdbc=jdbc; this.properties=properties; this.crypto=crypto; this.limits=limits; this.mail=mail;
        this.passwords=passwords;this.json=json;this.validator=validator;
        this.dummyPasswordHash=passwords.encode(UUID.randomUUID().toString());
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
    public record Profile(long id, String email, String fullName, String phone, String address,
                          String city,String state,String pincode,String landmark) {}
    public record Challenge(String challengeId, int expiresInSeconds, int resendAfterSeconds) {}
    public record Login(Profile profile, String token) {}
    public record Verification(Login login, boolean registrationRequired) {}
    private record CodeRow(String email, String hash, int attempts, Instant expiry, boolean consumed, String registration) {}
    private record PreparedRegistration(String fullName,String phone,String passwordHash,String address,
                                        String city,String state,String pincode,String landmark) {
        @Override public String toString() {return "PreparedRegistration[redacted]";}
    }

    public Challenge requestCode(String email, CustomerRegistration registration, boolean register, String ip) {
        requireEnabled();
        email=normalizeEmail(email);
        if(register && registration==null) throw new IllegalArgumentException("Complete the registration form to create your account.");
        if (!limits.allowSend(email, ip))
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Please wait before requesting another code.");
        PreparedRegistration prepared=register?prepare(registration):null;
        String normalized = email;
        return transactions.execute(status -> storeAndSendCode(normalized, prepared));
    }
    private PreparedRegistration prepare(CustomerRegistration registration) {
        if(!validator.validate(registration).isEmpty()) throw new IllegalArgumentException("Complete all required registration fields using valid details.");
        if(!registration.password().equals(registration.confirmPassword())) throw new IllegalArgumentException("Passwords do not match.");
        if(registration.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72)
            throw new IllegalArgumentException("Password must use at most 72 UTF-8 bytes.");
        if(registration.fullName().trim().isEmpty() || registration.city().trim().length()<2 || registration.state().trim().length()<2 || registration.address().trim().length()<8)
            throw new IllegalArgumentException("Enter your name and complete delivery address.");
        String phone=registration.phone().replaceAll("[^0-9]","");
        if(phone.length()==12) phone=phone.substring(2);
        return new PreparedRegistration(registration.fullName().trim(),phone,passwords.encode(registration.password()),
                registration.address().trim(),registration.city().trim(),registration.state().trim(),registration.pincode(),
                registration.landmark()==null?null:registration.landmark().trim());
    }
    private String serialize(PreparedRegistration registration) {
        if(registration==null) return null;
        try{return json.writeValueAsString(registration);}catch(com.fasterxml.jackson.core.JsonProcessingException ex){throw new IllegalStateException("Registration could not be prepared.");}
    }
    private PreparedRegistration deserialize(String value) {
        if(value==null) return null;
        try{return json.readValue(value,PreparedRegistration.class);}catch(com.fasterxml.jackson.core.JsonProcessingException ex){throw new IllegalStateException("Request a new registration code.");}
    }
    private Challenge storeAndSendCode(String email, PreparedRegistration registration) {
        String id=UUID.randomUUID().toString(), code=crypto.code();
        Instant now=Instant.now();
        // A resend invalidates every older code for this email.
        jdbc.update("UPDATE customer_email_challenges SET consumed_at=? WHERE email=? AND consumed_at IS NULL", Timestamp.from(now), email);
        jdbc.update("INSERT INTO customer_email_challenges(id,email,full_name,code_hash,attempts,created_at,expires_at,registration_json) VALUES(?,?,?,?,0,?,?,?)",
                id,email,registration==null?null:registration.fullName(),crypto.digest("otp:"+id+":"+code),Timestamp.from(now),Timestamp.from(now.plusSeconds(600)),serialize(registration));
        mail.sendCode(email,code);
        return new Challenge(id,600,60);
    }

    public Optional<Login> verify(String challengeId, String code, String ip, String previousToken) {
        return Optional.ofNullable(verify(challengeId,code,ip,previousToken,null).login());
    }
    public Verification verify(String challengeId, String code, String ip, String previousToken, CustomerRegistration registration) {
        requireEnabled();
        if (!limits.allowVerify(ip))
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many attempts. Please try later.");
        return transactions.execute(status -> verifyStoredCode(challengeId, code, previousToken, registration));
    }
    private Verification verifyStoredCode(String challengeId, String code, String previousToken, CustomerRegistration registration) {
        var rows=jdbc.query("SELECT email,code_hash,attempts,expires_at,consumed_at,registration_json FROM customer_email_challenges WHERE id=? FOR UPDATE",
                (rs,n)->new CodeRow(rs.getString(1),rs.getString(2),rs.getInt(3),rs.getTimestamp(4).toInstant(),rs.getTimestamp(5)!=null,rs.getString(6)),challengeId);
        if(rows.isEmpty()) return new Verification(null,false);
        var row=rows.getFirst(); Instant now=Instant.now();
        if(row.consumed() || row.attempts()>=5 || !row.expiry().isAfter(now)) return new Verification(null,false);
        jdbc.update("UPDATE customer_email_challenges SET attempts=attempts+1 WHERE id=?",challengeId);
        if(!crypto.matches(row.hash(),crypto.digest("otp:"+challengeId+":"+code))) return new Verification(null,false);
        var account=findByEmail(row.email());
        if(account.isEmpty()) {
            // Only reveal missing registration after proof of email ownership. Keep the
            // challenge usable so the customer can complete registration without another email.
            var prepared=deserialize(row.registration());
            if(prepared==null && registration!=null) prepared=prepare(registration);
            if(prepared==null) return new Verification(null,true);
            jdbc.update("INSERT INTO customer_accounts(email,full_name,email_verified_at,created_at,phone,password_hash,shipping_address,city,state,pincode,landmark) VALUES(?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING",
                    row.email(),prepared.fullName(),Timestamp.from(now),Timestamp.from(now),prepared.phone(),prepared.passwordHash(),prepared.address(),prepared.city(),prepared.state(),prepared.pincode(),prepared.landmark());
            account=findByEmail(row.email());
        }
        jdbc.update("UPDATE customer_email_challenges SET consumed_at=?,registration_json=NULL WHERE id=?",Timestamp.from(now),challengeId);
        return new Verification(createSession(account.orElseThrow(),previousToken,now),false);
    }
    public Optional<Login> passwordLogin(String email,String password,String ip,String previousToken) {
        requireEnabled();
        email=normalizeEmail(email);
        if(!limits.allowPasswordLogin(email,ip)) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Too many sign-in attempts. Try again later or use an email code.");
        var hashes=jdbc.queryForList("SELECT password_hash FROM customer_accounts WHERE email=?",String.class,email);
        String hash=hashes.isEmpty()||hashes.getFirst()==null?dummyPasswordHash:hashes.getFirst();
        boolean matched=passwords.matches(password,hash);
        if(!matched || hashes.isEmpty() || hashes.getFirst()==null) return Optional.empty();
        String normalized=email;
        return transactions.execute(status -> findByEmail(normalized).map(profile->createSession(profile,previousToken,Instant.now())));
    }
    private Login createSession(Profile profile,String previousToken,Instant now) {
        if(previousToken!=null) revoke(previousToken);
        String token=crypto.token();
        jdbc.update("INSERT INTO customer_sessions(token_hash,customer_id,created_at,expires_at) VALUES(?,?,?,?)",
                crypto.digest("session:"+token),profile.id(),Timestamp.from(now),Timestamp.from(now.plus(SESSION_LIFETIME)));
        // Bound active sessions per account; newest five survive.
        jdbc.update("DELETE FROM customer_sessions WHERE customer_id=? AND token_hash NOT IN (SELECT token_hash FROM customer_sessions WHERE customer_id=? ORDER BY created_at DESC LIMIT 5)",
                profile.id(),profile.id());
        return new Login(profile,token);
    }
    private Profile mapProfile(java.sql.ResultSet rs,int n) throws java.sql.SQLException {
        return new Profile(rs.getLong("id"),rs.getString("email"),rs.getString("full_name"),rs.getString("phone"),rs.getString("shipping_address"),rs.getString("city"),rs.getString("state"),rs.getString("pincode"),rs.getString("landmark"));
    }
    private Optional<Profile> findByEmail(String email) {
        return jdbc.query("SELECT * FROM customer_accounts WHERE email=?",this::mapProfile,email).stream().findFirst();
    }
    @Transactional(readOnly=true)
    public Optional<Profile> authenticate(String token) {
        if(!enabled() || token==null || !token.matches("[A-Za-z0-9_-]{43}")) return Optional.empty();
        return jdbc.query("SELECT a.* FROM customer_sessions s JOIN customer_accounts a ON a.id=s.customer_id WHERE s.token_hash=? AND s.expires_at>?",this::mapProfile,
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
    /** deliveryCode is shown only while a rider is bringing the parcel, so the customer can read it out. */
    public record AccountOrder(String orderCode, Instant createdAt, String paymentStatus, String fulfillmentStatus, long totalRupees,
                               String deliveryStatus, String deliveryCode) {}
    @Transactional(readOnly=true)
    public List<AccountOrder> orders(long customerId, int page) {
        return jdbc.query("SELECT order_code,created_at,payment_status,fulfillment_status,total_paise,delivery_status,delivery_otp FROM customer_orders WHERE customer_account_id=? ORDER BY created_at DESC,id DESC LIMIT 20 OFFSET ?",
                (rs,n)->{
                    String delivery=rs.getString(6);
                    boolean onTheWay=java.util.List.of("ASSIGNED","ACCEPTED_BY_RIDER","PICKED_UP","OUT_FOR_DELIVERY","FAILED_ATTEMPT").contains(delivery)
                            &&!"CANCELLED".equals(rs.getString(4))&&!"DELIVERED".equals(rs.getString(4));
                    return new AccountOrder(rs.getString(1),rs.getTimestamp(2).toInstant(),rs.getString(3),rs.getString(4),rs.getLong(5)/100,
                            delivery,onTheWay?rs.getString(7):null);
                },customerId,Math.min(10000,Math.max(0,page))*20);
    }
}
