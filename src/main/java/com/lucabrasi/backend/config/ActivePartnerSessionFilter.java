package com.lucabrasi.backend.config;

import com.lucabrasi.backend.repository.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Role grants cached in a session must not outlive a partner suspension. */
public class ActivePartnerSessionFilter extends OncePerRequestFilter {

    private final BrandPartnerRepository brands;
    private final DeliveryPartnerRepository riders;

    public ActivePartnerSessionFilter(
        BrandPartnerRepository brands,
        DeliveryPartnerRepository riders
    ) {
        this.brands = brands;
        this.riders = riders;
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain chain
    ) throws ServletException, IOException {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()) {
            boolean brand = auth
                .getAuthorities()
                .stream()
                .anyMatch(a -> "ROLE_BRAND_PARTNER".equals(a.getAuthority()));
            boolean rider = auth
                .getAuthorities()
                .stream()
                .anyMatch(a ->
                    "ROLE_DELIVERY_PARTNER".equals(a.getAuthority())
                );
            boolean active =
                (!brand ||
                    brands
                        .findByEmailIgnoreCase(auth.getName())
                        .map(p -> "APPROVED".equals(p.getStatus()))
                        .orElse(false)) &&
                (!rider ||
                    riders
                        .findByEmailIgnoreCase(auth.getName())
                        .map(p -> Boolean.TRUE.equals(p.getActive()))
                        .orElse(false));
            if (!active) {
                SecurityContextHolder.clearContext();
                var session = request.getSession(false);
                if (session != null) session.invalidate();
                response.sendError(
                    403,
                    "This partner account is paused or suspended."
                );
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
