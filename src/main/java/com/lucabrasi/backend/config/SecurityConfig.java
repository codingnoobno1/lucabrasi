package com.lucabrasi.backend.config;

import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
public class SecurityConfig {

    private final AppProperties properties;
    private final AdminLoginRateLimitFilter rateLimitFilter;

    public SecurityConfig(AppProperties properties, AdminLoginRateLimitFilter rateLimitFilter) {
        this.properties = properties;
        this.rateLimitFilter = rateLimitFilter;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(properties.getCorsOriginList());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Content-Type", "Authorization", "X-Requested-With", "X-XSRF-TOKEN"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        source.registerCorsConfiguration("/media/**", config);
        return source;
    }

    @Bean
    @Order(0)
    public SecurityFilterChain customerSecurityFilterChain(HttpSecurity http,
            com.lucabrasi.backend.customer.CustomerAccountService accounts,
            com.lucabrasi.backend.customer.CustomerAuthProperties customerProperties) throws Exception {
        var csrfRepository = new org.springframework.security.web.csrf.CookieCsrfTokenRepository();
        csrfRepository.setCookieName("LBI-CUSTOMER-XSRF");
        csrfRepository.setCookieCustomizer(cookie -> cookie.path("/api/v1/customer").httpOnly(true)
                .secure(customerProperties.isSecureCookie()).sameSite("Lax"));
        http.securityMatcher("/api/v1/customer/**")
            .cors(Customizer.withDefaults())
            .csrf(csrf -> csrf.csrfTokenRepository(csrfRepository)
                .csrfTokenRequestHandler(new org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler()))
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(cache -> cache.disable())
            .addFilterBefore(new com.lucabrasi.backend.customer.CustomerSessionFilter(accounts), UsernamePasswordAuthenticationFilter.class)
            .headers(headers -> headers.cacheControl(Customizer.withDefaults()).frameOptions(frame -> frame.deny()))
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((request,response,exception) -> {
                    response.setStatus(401); response.setContentType("application/json");
                    response.getWriter().write("{\"error\":\"Sign in to access your account.\"}");
                })
                .accessDeniedHandler((request,response,exception) -> {
                    response.setStatus(403); response.setContentType("application/json");
                    response.getWriter().write("{\"error\":\"Security check failed. Refresh and try again.\"}");
                }))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/v1/customer/config", "/api/v1/customer/csrf", "/api/v1/customer/code", "/api/v1/customer/verify", "/api/v1/customer/login").permitAll()
                .anyRequest().hasRole("CUSTOMER"));
        return http.build();
    }

    @Bean
    @Order(0)
    public SecurityFilterChain mobileSecurityFilterChain(HttpSecurity http,
            com.lucabrasi.backend.mobile.MobileTokenService tokens) throws Exception {
        http.securityMatcher("/api/mobile/**")
            .csrf(csrf -> csrf.disable())
            .cors(Customizer.withDefaults())
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .addFilterBefore(new com.lucabrasi.backend.mobile.MobileTokenFilter(tokens), UsernamePasswordAuthenticationFilter.class)
            .exceptionHandling(e -> e
                .authenticationEntryPoint((req, res, ex) -> mobileError(res, 401, "unauthorized", "Sign in again: the token is missing, expired or no longer active."))
                .accessDeniedHandler((req, res, ex) -> mobileError(res, 403, "forbidden", "This login can't use this call.")))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/mobile/v1/auth/login").permitAll()
                .requestMatchers("/api/mobile/v1/rider/**").hasRole("DELIVERY_PARTNER")
                .requestMatchers("/api/mobile/v1/partner/**").hasRole("BRAND_PARTNER")
                .anyRequest().hasAnyRole("DELIVERY_PARTNER", "BRAND_PARTNER"));
        return http.build();
    }

    private static void mobileError(jakarta.servlet.http.HttpServletResponse res, int status, String code, String message)
            throws java.io.IOException {
        res.setStatus(status);
        res.setContentType("application/json");
        res.getWriter().write("{\"error\":\"" + code + "\",\"message\":\"" + message + "\"}");
    }

    @Bean
    @Order(1)
    public SecurityFilterChain apiSecurityFilterChain(HttpSecurity http) throws Exception {
        http
            .securityMatcher("/api/**", "/media/**", "/actuator/health", "/actuator/health/**", "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html")
            .cors(Customizer.withDefaults())
            .csrf(csrf -> csrf.disable())
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .headers(headers -> headers
                .contentTypeOptions(Customizer.withDefaults())
                .frameOptions(frame -> frame.deny())
                .referrerPolicy(ref -> ref.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
            )
            .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain adminSecurityFilterChain(HttpSecurity http,
            com.lucabrasi.backend.repository.BrandPartnerRepository brands,
            com.lucabrasi.backend.repository.DeliveryPartnerRepository riders) throws Exception {
        http
            .addFilterBefore(new ActivePartnerSessionFilter(brands,riders),org.springframework.security.web.access.intercept.AuthorizationFilter.class)
            .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class)
            .headers(headers -> headers
                .contentTypeOptions(Customizer.withDefaults())
                .frameOptions(frame -> frame.sameOrigin())
                .referrerPolicy(ref -> ref.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
            )
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/", "/admin/login", "/admin/admin.css", "/admin/admin.js", "/admin/luca-brasi-monogram.svg", "/seed-media/**", "/favicon.ico", "/error").permitAll()
                .requestMatchers("/admin/stores", "/admin/stores/**").hasRole("ADMIN")
                .requestMatchers(org.springframework.http.HttpMethod.POST,"/admin/brand-partners/**").hasRole("ADMIN")
                .requestMatchers("/admin/dispatch", "/admin/coverage", "/admin/coverage/**", "/admin/customers", "/admin/customers/**", "/admin/messages", "/admin/messages/**", "/admin/payments")
                    .hasAnyRole("ADMIN", "OPERATIONS")
                .requestMatchers("/admin/settings", "/admin/settings/**").hasRole("ADMIN")
                .requestMatchers("/admin/products", "/admin/products/**", "/admin/pricing", "/admin/pricing/**")
                    .hasAnyRole("ADMIN", "CATALOG_EDITOR")
                .requestMatchers("/admin/orders", "/admin/orders/**", "/admin/brand-partners", "/admin/brand-partners/**",
                    "/admin/delivery-partners", "/admin/delivery-partners/**", "/admin/collabs", "/admin/collabs/**",
                    "/admin/refunds", "/admin/refunds/**", "/admin/coupons", "/admin/coupons/**",
                    "/admin/enquiries", "/admin/enquiries/**", "/admin/reviews", "/admin/reviews/**")
                    .hasAnyRole("ADMIN", "OPERATIONS")
                .requestMatchers("/admin", "/admin/").hasAnyRole("ADMIN", "CATALOG_EDITOR", "OPERATIONS")
                .requestMatchers("/admin/**").hasRole("ADMIN")
                .requestMatchers("/brand-partner/**").hasAnyRole("BRAND_PARTNER", "ADMIN")
                .requestMatchers("/delivery-partner/**").hasAnyRole("DELIVERY_PARTNER", "ADMIN")
                .anyRequest().authenticated()
            )
            .sessionManagement(sm -> sm
                .sessionFixation().migrateSession()
                .maximumSessions(2)
            )
            .formLogin(form -> form
                .loginPage("/admin/login")
                .loginProcessingUrl("/admin/login")
                .successHandler(roleBasedSuccessHandler())
                .failureUrl("/admin/login?error=true")
                .permitAll()
            )
            .logout(logout -> logout
                .logoutUrl("/admin/logout")
                .logoutSuccessUrl("/admin/login?logout=true")
                .invalidateHttpSession(true)
                .deleteCookies("JSESSIONID")
                .permitAll()
            );
        return http.build();
    }

    @Bean
    public AuthenticationSuccessHandler roleBasedSuccessHandler() {
        return (request, response, authentication) -> {
            boolean isBrandPartner = authentication.getAuthorities().stream()
                    .anyMatch(a -> "ROLE_BRAND_PARTNER".equals(a.getAuthority()));
            boolean isDeliveryPartner = authentication.getAuthorities().stream()
                    .anyMatch(a -> "ROLE_DELIVERY_PARTNER".equals(a.getAuthority()));
            if (isBrandPartner) {
                response.sendRedirect("/brand-partner");
            } else if (isDeliveryPartner) {
                response.sendRedirect("/delivery-partner");
            } else {
                response.sendRedirect("/admin");
            }
        };
    }
}
