package com.lucabrasi.backend.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "admin_activity")
public class AdminActivity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 180)
    private String actor;
    @Column(name = "entity_type", nullable = false, length = 24)
    private String entityType;
    @Column(name = "entity_ref", nullable = false, length = 60)
    private String entityRef;
    @Column(nullable = false, length = 60)
    private String action;
    @Column(length = 500)
    private String detail;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public AdminActivity() { }
    public AdminActivity(String actor, String entityType, String entityRef, String action, String detail) {
        this.actor = actor;
        this.entityType = entityType;
        this.entityRef = entityRef;
        this.action = action;
        this.detail = detail;
    }
    public Long getId() { return id; }
    public String getActor() { return actor; }
    public String getEntityType() { return entityType; }
    public String getEntityRef() { return entityRef; }
    public String getAction() { return action; }
    public String getDetail() { return detail; }
    public Instant getCreatedAt() { return createdAt; }
}
