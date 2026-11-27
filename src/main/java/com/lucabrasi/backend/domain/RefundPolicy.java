package com.lucabrasi.backend.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "refund_policies")
public class RefundPolicy {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "policy_code", nullable = false, unique = true, length = 40)
    private String policyCode;

    @Column(nullable = false, length = 180)
    private String title;

    @Column(name = "category_scope", nullable = false, length = 60)
    private String categoryScope = "ALL";

    @Column(name = "return_window_days", nullable = false)
    private Integer returnWindowDays = 7;

    @Column(name = "exchange_window_days", nullable = false)
    private Integer exchangeWindowDays = 14;

    @Column(name = "refund_mode", nullable = false, length = 40)
    private String refundMode = "ORIGINAL_PAYMENT";

    @Column(name = "restocking_fee_percent", nullable = false)
    private Integer restockingFeePercent = 0;

    @Column(name = "requires_unworn_tags", nullable = false)
    private Boolean requiresUnwornTags = true;

    @Column(name = "requires_box_intact", nullable = false)
    private Boolean requiresBoxIntact = true;

    @Column(name = "auto_approve_under_rupees", nullable = false)
    private Integer autoApproveUnderRupees = 0;

    @Column(name = "conditions_text", nullable = false, columnDefinition = "TEXT")
    private String conditionsText;

    @Column(nullable = false)
    private Boolean active = true;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PrePersist
    @PreUpdate
    void touch() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getPolicyCode() { return policyCode; }
    public void setPolicyCode(String policyCode) { this.policyCode = policyCode; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getCategoryScope() { return categoryScope; }
    public void setCategoryScope(String categoryScope) { this.categoryScope = categoryScope; }
    public Integer getReturnWindowDays() { return returnWindowDays; }
    public void setReturnWindowDays(Integer returnWindowDays) { this.returnWindowDays = returnWindowDays; }
    public Integer getExchangeWindowDays() { return exchangeWindowDays; }
    public void setExchangeWindowDays(Integer exchangeWindowDays) { this.exchangeWindowDays = exchangeWindowDays; }
    public String getRefundMode() { return refundMode; }
    public void setRefundMode(String refundMode) { this.refundMode = refundMode; }
    public Integer getRestockingFeePercent() { return restockingFeePercent; }
    public void setRestockingFeePercent(Integer restockingFeePercent) { this.restockingFeePercent = restockingFeePercent; }
    public Boolean getRequiresUnwornTags() { return requiresUnwornTags; }
    public void setRequiresUnwornTags(Boolean requiresUnwornTags) { this.requiresUnwornTags = requiresUnwornTags; }
    public Boolean getRequiresBoxIntact() { return requiresBoxIntact; }
    public void setRequiresBoxIntact(Boolean requiresBoxIntact) { this.requiresBoxIntact = requiresBoxIntact; }
    public Integer getAutoApproveUnderRupees() { return autoApproveUnderRupees; }
    public void setAutoApproveUnderRupees(Integer autoApproveUnderRupees) { this.autoApproveUnderRupees = autoApproveUnderRupees; }
    public String getConditionsText() { return conditionsText; }
    public void setConditionsText(String conditionsText) { this.conditionsText = conditionsText; }
    public Boolean getActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }
    public Instant getUpdatedAt() { return updatedAt; }
}
