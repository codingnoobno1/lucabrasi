package com.lucabrasi.backend.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "store_settings")
public class StoreSettings {

    @Id
    private Long id = 1L;

    @Column(name = "brand_name", nullable = false, length = 150)
    private String brandName = "Luca Brasi International";

    @Column(nullable = false, length = 300)
    private String address = "218, Lakshmi Garden, Yamuna Nagar, Haryana";

    @Column(nullable = false, length = 180)
    private String email = "lucabrasiinternational@gmail.com";

    @Column(name = "whatsapp_number", length = 30)
    private String whatsappNumber;

    @Column(name = "support_phone", length = 30)
    private String supportPhone;

    @Column(name = "support_hours", length = 120)
    private String supportHours;

    @Column(name = "active_theme_id", nullable = false, length = 60)
    private String activeThemeId = "royal-blue-prestige";

    @Column(name = "free_delivery_threshold", nullable = false)
    private Integer freeDeliveryThreshold = 2999;

    @Column(name = "flat_delivery_fee", nullable = false)
    private Integer flatDeliveryFee = 149;

    @Column(name = "default_offer_title", nullable = false, length = 120)
    private String defaultOfferTitle = "Launch Offer";

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getBrandName() { return brandName; }
    public void setBrandName(String brandName) { this.brandName = brandName; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getWhatsappNumber() { return whatsappNumber; }
    public void setWhatsappNumber(String whatsappNumber) { this.whatsappNumber = whatsappNumber; }
    public String getSupportPhone() { return supportPhone; }
    public void setSupportPhone(String supportPhone) { this.supportPhone = supportPhone; }
    public String getSupportHours() { return supportHours; }
    public void setSupportHours(String supportHours) { this.supportHours = supportHours; }
    public String getActiveThemeId() { return activeThemeId; }
    public void setActiveThemeId(String activeThemeId) { this.activeThemeId = activeThemeId; }
    public Integer getFreeDeliveryThreshold() { return freeDeliveryThreshold; }
    public void setFreeDeliveryThreshold(Integer freeDeliveryThreshold) { this.freeDeliveryThreshold = freeDeliveryThreshold; }
    public Integer getFlatDeliveryFee() { return flatDeliveryFee; }
    public void setFlatDeliveryFee(Integer flatDeliveryFee) { this.flatDeliveryFee = flatDeliveryFee; }
    public String getDefaultOfferTitle() { return defaultOfferTitle; }
    public void setDefaultOfferTitle(String defaultOfferTitle) { this.defaultOfferTitle = defaultOfferTitle; }
    public Instant getUpdatedAt() { return updatedAt; }
}
