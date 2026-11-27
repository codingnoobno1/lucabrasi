package com.lucabrasi.backend.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "refund_requests")
public class RefundRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "refund_code", nullable = false, unique = true, length = 40)
    private String refundCode;

    @Column(name = "order_id", nullable = false)
    private Long orderId;

    @Column(name = "order_code", nullable = false, length = 40)
    private String orderCode;

    @Column(name = "customer_name", nullable = false, length = 150)
    private String customerName;

    @Column(name = "customer_contact", nullable = false, length = 180)
    private String customerContact;

    @Column(name = "request_type", nullable = false, length = 40)
    private String requestType = "REFUND";

    @Column(nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "requested_amount_paise", nullable = false)
    private Long requestedAmountPaise = 0L;

    @Column(name = "approved_amount_paise", nullable = false)
    private Long approvedAmountPaise = 0L;

    @Column(name = "policy_code", length = 40)
    private String policyCode;

    @Column(nullable = false, length = 30)
    private String status = "REQUESTED";

    @Column(name = "admin_note", columnDefinition = "TEXT")
    private String adminNote;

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

    public long getRequestedRupees() { return requestedAmountPaise / 100L; }
    public long getApprovedRupees() { return approvedAmountPaise / 100L; }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getRefundCode() { return refundCode; }
    public void setRefundCode(String refundCode) { this.refundCode = refundCode; }
    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }
    public String getOrderCode() { return orderCode; }
    public void setOrderCode(String orderCode) { this.orderCode = orderCode; }
    public String getCustomerName() { return customerName; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }
    public String getCustomerContact() { return customerContact; }
    public void setCustomerContact(String customerContact) { this.customerContact = customerContact; }
    public String getRequestType() { return requestType; }
    public void setRequestType(String requestType) { this.requestType = requestType; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public Long getRequestedAmountPaise() { return requestedAmountPaise; }
    public void setRequestedAmountPaise(Long requestedAmountPaise) { this.requestedAmountPaise = requestedAmountPaise; }
    public Long getApprovedAmountPaise() { return approvedAmountPaise; }
    public void setApprovedAmountPaise(Long approvedAmountPaise) { this.approvedAmountPaise = approvedAmountPaise; }
    public String getPolicyCode() { return policyCode; }
    public void setPolicyCode(String policyCode) { this.policyCode = policyCode; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getAdminNote() { return adminNote; }
    public void setAdminNote(String adminNote) { this.adminNote = adminNote; }
    public String getDecidedBy() { return decidedBy; }
    public void setDecidedBy(String decidedBy) { this.decidedBy = decidedBy; }
    public Instant getDecidedAt() { return decidedAt; }
    public void setDecidedAt(Instant decidedAt) { this.decidedAt = decidedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
