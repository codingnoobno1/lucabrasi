package com.lucabrasi.backend.service;

import com.lucabrasi.backend.domain.AdminUser;
import com.lucabrasi.backend.repository.AdminUserRepository;
import java.util.List;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class AdminUserDetailsService implements UserDetailsService {

    private final AdminUserRepository repository;

    public AdminUserDetailsService(AdminUserRepository repository) {
        this.repository = repository;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        AdminUser admin = repository.findByEmailIgnoreCase(username)
                .filter(u -> Boolean.TRUE.equals(u.getActive()))
                .orElseThrow(() -> new UsernameNotFoundException("Admin user not found: " + username));
        return new User(
                admin.getEmail(),
                admin.getPasswordHash(),
                List.of(new SimpleGrantedAuthority(admin.getRole()))
        );
    }
}
