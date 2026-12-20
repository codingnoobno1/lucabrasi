package com.lucabrasi.backend.store;

import com.lucabrasi.backend.domain.BrandPartner;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "stores")
public class Store {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "partner_id")
    public BrandPartner partner;

    @Column(nullable = false, length = 100)
    public String slug;

    @Column(nullable = false, length = 160)
    public String name;

    @Column(nullable = false, length = 1000)
    public String description = "";

    @Column(nullable = false, length = 20)
    public String status = "DRAFT";

    @Column(name = "deal_type", nullable = false, length = 30)
    public String dealType = "SHARED_CATALOG";

    @Column(name = "deal_version", nullable = false)
    public int dealVersion = 1;

    @Column(name = "commission_percent", nullable = false)
    public int commissionPercent;

    @Column(name = "delivery_pincodes", nullable = false, length = 1000)
    public String deliveryPincodes = "";

    @Column(name = "created_at", nullable = false, updatable = false)
    public Instant createdAt = Instant.now();

    public Long getId() {
        return id;
    }

    public String getSlug() {
        return slug;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public BrandPartner getPartner() {
        return partner;
    }

    public String getDealType() {
        return dealType;
    }

    public int getDealVersion() {
        return dealVersion;
    }

    public int getCommissionPercent() {
        return commissionPercent;
    }

    public String getDeliveryPincodes() {
        return deliveryPincodes;
    }

    public boolean isPublic() {
        return (
            "ACTIVE".equals(status) &&
            (partner == null || "APPROVED".equals(partner.getStatus()))
        );
    }
}
