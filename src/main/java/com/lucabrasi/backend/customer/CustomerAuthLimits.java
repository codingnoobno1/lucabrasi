package com.lucabrasi.backend.customer;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.sql.Timestamp;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomerAuthLimits {
    private final JdbcTemplate jdbc;
    private final CustomerAuthCrypto crypto;
    private final CustomerAuthProperties properties;
    public CustomerAuthLimits(JdbcTemplate jdbc, CustomerAuthCrypto crypto, CustomerAuthProperties properties) { this.jdbc = jdbc; this.crypto = crypto; this.properties = properties; }
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean allowSend(String email, String ip) {
        Instant now = Instant.now();
        return take("send-ip:" + ip, 30, 0, now)
            && take("send-email:" + email, 6, 60, now);
    }
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean allowVerify(String ip) { return take("verify-ip:" + ip, 120, 0, Instant.now()); }
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean allowPasswordLogin(String email,String ip) {
        Instant now=Instant.now();
        return take("password-ip:"+ip,120,0,now) && take("password-email:"+email,20,0,now);
    }
    private boolean take(String source, int max, int cooldown, Instant now) {
        Instant start = now.truncatedTo(ChronoUnit.HOURS);
        String key = crypto.digest("limit:" + source);
        jdbc.update("INSERT INTO customer_auth_limits(bucket_key,window_start,requests,last_requested_at) VALUES(?,?,0,?) ON CONFLICT DO NOTHING",
                key, Timestamp.from(start), Timestamp.from(Instant.EPOCH));
        return jdbc.update("UPDATE customer_auth_limits SET requests=CASE WHEN window_start < ? THEN 1 ELSE requests+1 END,window_start=?,last_requested_at=? WHERE bucket_key=? AND (window_start < ? OR requests < ?) AND (?=0 OR last_requested_at <= ?)",
                Timestamp.from(start),Timestamp.from(start),Timestamp.from(now), key,Timestamp.from(start),max,cooldown,Timestamp.from(now.minusSeconds(cooldown))) == 1;
    }
}
