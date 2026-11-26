package com.lucabrasi.backend.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "price_audit_logs")
public class PriceAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "product_sku", nullable = false, length = 40)
    private String productSku;

    @Column(nullable = false, length = 120)
    private String actor;

    @Column(name = "old_mrp", nullable = false)
    private Integer oldMrp;

    @Column(name = "new_mrp", nullable = false)
    private Integer newMrp;

    @Column(name = "old_price", nullable = false)
    private Integer oldPrice;

    @Column(name = "new_price", nullable = false)
    private Integer newPrice;

    @Column(name = "old_offer", length = 120)
    private String oldOffer;

    @Column(name = "new_offer", length = 120)
    private String newOffer;

    @Column(length = 250)
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public Long getId() { return id; }
    public Long getProductId() { return productId; }
    public void setProductId(Long productId) { this.productId = productId; }
    public String getProductSku() { return productSku; }
    public void setProductSku(String productSku) { this.productSku = productSku; }
    public String getActor() { return actor; }
    public void setActor(String actor) { this.actor = actor; }
    public Integer getOldMrp() { return oldMrp; }
    public void setOldMrp(Integer oldMrp) { this.oldMrp = oldMrp; }
    public Integer getNewMrp() { return newMrp; }
    public void setNewMrp(Integer newMrp) { this.newMrp = newMrp; }
    public Integer getOldPrice() { return oldPrice; }
    public void setOldPrice(Integer oldPrice) { this.oldPrice = oldPrice; }
    public Integer getNewPrice() { return newPrice; }
    public void setNewPrice(Integer newPrice) { this.newPrice = newPrice; }
    public String getOldOffer() { return oldOffer; }
    public void setOldOffer(String oldOffer) { this.oldOffer = oldOffer; }
    public String getNewOffer() { return newOffer; }
    public void setNewOffer(String newOffer) { this.newOffer = newOffer; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public Instant getCreatedAt() { return createdAt; }
}
