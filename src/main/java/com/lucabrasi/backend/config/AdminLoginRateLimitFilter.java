package com.lucabrasi.backend.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Lightweight per-IP sliding-window rate limiter protecting /admin/login against credential stuffing
 * and optional TOTP verification gate when APP_ADMIN_TOTP_SECRET is configured.
 */
@Component
public class AdminLoginRateLimitFilter extends OncePerRequestFilter {

    private final AppProperties.Admin adminProps;
    private final com.lucabrasi.backend.repository.AdminUserRepository users;
    private final ConcurrentHashMap<String, Deque<Long>> attemptsByIp = new ConcurrentHashMap<>();

    public AdminLoginRateLimitFilter(AppProperties properties,com.lucabrasi.backend.repository.AdminUserRepository users) {
        this.adminProps = properties.getAdmin();
        this.users = users;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if ("POST".equalsIgnoreCase(request.getMethod()) && "/admin/login".equals(request.getRequestURI())) {
            String clientIp = extractClientIp(request);
            long nowMs = Instant.now().toEpochMilli();
            long windowMs = adminProps.getLoginWindowMinutes() * 60_000L;

            Deque<Long> timestamps = attemptsByIp.computeIfAbsent(clientIp, k -> new ArrayDeque<>());
            synchronized (timestamps) {
                while (!timestamps.isEmpty() && nowMs - timestamps.peekFirst() > windowMs) {
                    timestamps.pollFirst();
                }
                if (timestamps.size() >= adminProps.getLoginMaxAttempts()) {
                    response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
                    response.sendRedirect("/admin/login?ratelimited=true");
                    return;
                }
                timestamps.addLast(nowMs);
            }

            // Optional lightweight TOTP MFA gate when APP_ADMIN_TOTP_SECRET is configured
            String username=request.getParameter("username");
            boolean partner=username!=null&&users.findByEmailIgnoreCase(username).map(u->
                    "ROLE_BRAND_PARTNER".equals(u.getRole())||"ROLE_DELIVERY_PARTNER".equals(u.getRole())).orElse(false);
            if (!partner && adminProps.getTotpSecret() != null && !adminProps.getTotpSecret().isBlank()) {
                String otp = request.getParameter("otp");
                if (!TotpUtil.verifyCode(adminProps.getTotpSecret(), otp)) {
                    response.sendRedirect("/admin/login?mfa=true");
                    return;
                }
            }
        }
        filterChain.doFilter(request, response);
    }

    private String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
    }
}
