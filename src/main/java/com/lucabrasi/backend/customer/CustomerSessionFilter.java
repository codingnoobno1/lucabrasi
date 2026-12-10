package com.lucabrasi.backend.customer;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public class CustomerSessionFilter extends OncePerRequestFilter {
    private final CustomerAccountService accounts;
    public CustomerSessionFilter(CustomerAccountService accounts) { this.accounts=accounts; }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        // Ignore the staff JSESSIONID: customer and privileged identities never share authentication.
        SecurityContextHolder.clearContext();
        accounts.authenticate(request).ifPresent(profile -> {
            var context=SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(profile,null,List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
            SecurityContextHolder.setContext(context);
        });
        response.setHeader("Cache-Control","no-store");
        chain.doFilter(request,response);
    }
}
