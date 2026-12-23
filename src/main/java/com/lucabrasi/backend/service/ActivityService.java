package com.lucabrasi.backend.service;

import com.lucabrasi.backend.domain.AdminActivity;
import com.lucabrasi.backend.repository.AdminActivityRepository;
import java.util.List;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records who changed what. Called inside the same transaction as the change, so a change that
 * fails leaves no record. Never pass passwords, delivery codes or other secrets as detail.
 */
@Service
public class ActivityService {
    public static final String ORDER = "ORDER";
    public static final String BRAND_PARTNER = "BRAND_PARTNER";
    public static final String RIDER = "RIDER";
    public static final String REFUND = "REFUND";
    public static final String COLLAB = "COLLAB";

    private final AdminActivityRepository repository;

    public ActivityService(AdminActivityRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public void record(String entityType, String entityRef, String action, String detail) {
        if (entityRef == null || entityRef.isBlank()) return;
        var auth = SecurityContextHolder.getContext().getAuthentication();
        String actor = auth != null && auth.isAuthenticated() && auth.getName() != null ? auth.getName() : "system";
        String cleanDetail = detail == null || detail.isBlank() ? null : (detail.length() > 500 ? detail.substring(0, 500) : detail);
        repository.save(new AdminActivity(cut(actor, 180), entityType, cut(entityRef, 60), cut(action, 60), cleanDetail));
    }

    @Transactional(readOnly = true)
    public List<AdminActivity> forEntity(String entityType, String entityRef) {
        return repository.findTop50ByEntityTypeAndEntityRefOrderByCreatedAtDescIdDesc(entityType, entityRef);
    }

    @Transactional(readOnly = true)
    public List<AdminActivity> recent(String entityType) {
        return repository.findTop30ByEntityTypeOrderByCreatedAtDescIdDesc(entityType);
    }

    @Transactional(readOnly = true)
    public List<AdminActivity> latest() {
        return repository.findTop8ByOrderByCreatedAtDescIdDesc();
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
