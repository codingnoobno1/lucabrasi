package com.lucabrasi.backend.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "collab_requests")
public class CollabRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_code", nullable = false, unique = true, length = 40)
    private String requestCode;

    @Column(name = "requester_name", nullable = false, length = 140)
    private String requesterName;

    @Column(name = "brand_or_handle", nullable = false, length = 160)
    private String brandOrHandle;

    @Column(nullable = false, length = 180)
    private String email;

    @Column(length = 30)
    private String phone;

    @Column(length = 100)
    private String city;

    @Column(name = "collab_type", nullable = false, length = 50)
    private String collabType = "BRAND_PARTNERSHIP";

    @Column(name = "proposed_budget_or_tier", length = 120)
    private String proposedBudgetOrTier;

    @Column(name = "proposal_summary", nullable = false, columnDefinition = "TEXT")
    private String proposalSummary;

    @Column(name = "portfolio_url", length = 500)
    private String portfolioUrl;

    @Column(nullable = false, length = 30)
    private String status = "PENDING";

    @Column(name = "admin_decision_note", columnDefinition = "TEXT")
    private String adminDecisionNote;

    @Column(name = "decided_by", length = 180)
    private String decidedBy;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getRequestCode() { return requestCode; }
    public void setRequestCode(String requestCode) { this.requestCode = requestCode; }
    public String getRequesterName() { return requesterName; }
    public void setRequesterName(String requesterName) { this.requesterName = requesterName; }
    public String getBrandOrHandle() { return brandOrHandle; }
    public void setBrandOrHandle(String brandOrHandle) { this.brandOrHandle = brandOrHandle; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getCollabType() { return collabType; }
    public void setCollabType(String collabType) { this.collabType = collabType; }
    public String getProposedBudgetOrTier() { return proposedBudgetOrTier; }
    public void setProposedBudgetOrTier(String proposedBudgetOrTier) { this.proposedBudgetOrTier = proposedBudgetOrTier; }
    public String getProposalSummary() { return proposalSummary; }
    public void setProposalSummary(String proposalSummary) { this.proposalSummary = proposalSummary; }
    public String getPortfolioUrl() { return portfolioUrl; }
    public void setPortfolioUrl(String portfolioUrl) { this.portfolioUrl = portfolioUrl; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getAdminDecisionNote() { return adminDecisionNote; }
    public void setAdminDecisionNote(String adminDecisionNote) { this.adminDecisionNote = adminDecisionNote; }
    public String getDecidedBy() { return decidedBy; }
    public void setDecidedBy(String decidedBy) { this.decidedBy = decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public void setDecidedAt(Instant decidedAt) { this.decidedAt = decidedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
