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

    @Column(name = "instagram_url", length = 500)
    private String instagramUrl = "https://www.instagram.com/lucabrasiinternational/";

    @Column(name = "facebook_url", length = 500)
    private String facebookUrl = "https://www.facebook.com/lucabrasiinternational/";

    @Column(name = "linkedin_url", length = 500)
    private String linkedinUrl = "https://www.linkedin.com/company/luca-brasi-international/";

    @Column(name = "owner_name", length = 120)
    private String ownerName = "Tarun";

    @Column(name = "owner_title", length = 160)
    private String ownerTitle = "Founder & Managing Director, Luca Brasi International";

    @Column(name = "owner_description", columnDefinition = "TEXT")
    private String ownerDescription = "Driven by a passion for timeless menswear and authentic full-grain leather craftsmanship, Tarun founded Luca Brasi International in Yamuna Nagar, Haryana with a clear vision: bring international-standard formal footwear, tailored shirts, blazers, and modern essentials across India through honest materials, trusted showroom partners, and personal accountability on every order.";

    @Column(name = "owner_photo_url", length = 500)
    private String ownerPhotoUrl = "";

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
    public String getInstagramUrl() { return instagramUrl; }
    public void setInstagramUrl(String instagramUrl) { this.instagramUrl = instagramUrl; }
    public String getFacebookUrl() { return facebookUrl; }
    public void setFacebookUrl(String facebookUrl) { this.facebookUrl = facebookUrl; }
    public String getLinkedinUrl() { return linkedinUrl; }
    public void setLinkedinUrl(String linkedinUrl) { this.linkedinUrl = linkedinUrl; }
    public String getOwnerName() { return ownerName; }
    public void setOwnerName(String ownerName) { this.ownerName = ownerName; }
    public String getOwnerTitle() { return ownerTitle; }
    public void setOwnerTitle(String ownerTitle) { this.ownerTitle = ownerTitle; }
    public String getOwnerDescription() { return ownerDescription; }
    public void setOwnerDescription(String ownerDescription) { this.ownerDescription = ownerDescription; }
    public String getOwnerPhotoUrl() { return ownerPhotoUrl; }
    public void setOwnerPhotoUrl(String ownerPhotoUrl) { this.ownerPhotoUrl = ownerPhotoUrl; }
    public Instant getUpdatedAt() { return updatedAt; }
}
