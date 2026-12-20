package com.lucabrasi.backend.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "products")
public class Product {
    @Column(name="unassigned_quantity",nullable=false,updatable=false) private int unassignedQuantity;
    @Column(name="inventory_status",nullable=false,updatable=false,length=20) private String inventoryStatus="UNASSIGNED";
    @Column(nullable=false,updatable=false) private boolean demo;
    public int getUnassignedQuantity() {return unassignedQuantity;}
    public void setUnassignedQuantity(int value) {unassignedQuantity=value;}
    public String getInventoryStatus() {return inventoryStatus;}
    public boolean isDemo() {return demo;}

    @Column(name="owner_partner_id")
    private Long ownerPartnerId;
    public Long getOwnerPartnerId() { return ownerPartnerId; }
    public void setOwnerPartnerId(Long value) { ownerPartnerId=value; }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sku_code", nullable = false, unique = true, length = 40)
    private String skuCode;

    @Column(nullable = false, unique = true, length = 140)
    private String slug;

    @Column(nullable = false, length = 180)
    private String name;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false)
    private Integer mrp;

    @Column(nullable = false)
    private Integer price;

    @Column(name = "offer_title", nullable = false, length = 120)
    private String offerTitle = "Launch Offer";

    @Column(length = 80)
    private String badge;

    @Column(name = "primary_image_url", nullable = false, length = 500)
    private String primaryImageUrl;

    @Column(name = "video_url", length = 500)
    private String videoUrl;

    @Column(length = 300)
    private String material;

    @Column(length = 300)
    private String care;

    @Column(name = "sizes_json", nullable = false, columnDefinition = "TEXT")
    private String sizesJson = "[]";

    @Column(name = "colours_json", nullable = false, columnDefinition = "TEXT")
    private String coloursJson = "[]";

    @Column(name = "specifications_json", nullable = false, columnDefinition = "TEXT")
    private String specificationsJson = "[]";

    @Column(name = "stock_quantity", nullable = false,updatable=false)
    private Integer stockQuantity = 0;

    @Column(name = "rating_avg", nullable = false)
    private Double ratingAvg = 4.7;

    @Column(name = "review_count", nullable = false)
    private Integer reviewCount = 0;

    @Column(nullable = false)
    private Boolean active = true;

    @Column(nullable = false)
    private Boolean featured = false;

    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("sortOrder ASC, id ASC")
    private List<ProductMedia> media = new ArrayList<>();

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

    public int getDiscountPercent() {
        if (mrp == null || price == null || mrp <= 0 || price >= mrp) return 0;
        return (int) Math.round(((double) (mrp - price) / mrp) * 100.0);
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getSkuCode() { return skuCode; }
    public void setSkuCode(String skuCode) { this.skuCode = skuCode; }
    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public Category getCategory() { return category; }
    public void setCategory(Category category) { this.category = category; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public Integer getMrp() { return mrp; }
    public void setMrp(Integer mrp) { this.mrp = mrp; }
    public Integer getPrice() { return price; }
    public void setPrice(Integer price) { this.price = price; }
    public String getOfferTitle() { return offerTitle; }
    public void setOfferTitle(String offerTitle) { this.offerTitle = offerTitle; }
    public String getBadge() { return badge; }
    public void setBadge(String badge) { this.badge = badge; }
    public String getPrimaryImageUrl() { return primaryImageUrl; }
    public void setPrimaryImageUrl(String primaryImageUrl) { this.primaryImageUrl = primaryImageUrl; }
    public String getVideoUrl() { return videoUrl; }
    public void setVideoUrl(String videoUrl) { this.videoUrl = videoUrl; }
    public String getMaterial() { return material; }
    public void setMaterial(String material) { this.material = material; }
    public String getCare() { return care; }
    public void setCare(String care) { this.care = care; }
    public String getSizesJson() { return sizesJson; }
    public void setSizesJson(String sizesJson) { this.sizesJson = sizesJson; }
    public String getColoursJson() { return coloursJson; }
    public void setColoursJson(String coloursJson) { this.coloursJson = coloursJson; }
    public String getSpecificationsJson() { return specificationsJson; }
    public void setSpecificationsJson(String specificationsJson) { this.specificationsJson = specificationsJson; }
    public Integer getStockQuantity() { return stockQuantity; }
    public void setStockQuantity(Integer stockQuantity) { this.stockQuantity = stockQuantity; }
    public Double getRatingAvg() { return ratingAvg; }
    public void setRatingAvg(Double ratingAvg) { this.ratingAvg = ratingAvg; }
    public Integer getReviewCount() { return reviewCount; }
    public void setReviewCount(Integer reviewCount) { this.reviewCount = reviewCount; }
    public Boolean getActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }
    public Boolean getFeatured() { return featured; }
    public void setFeatured(Boolean featured) { this.featured = featured; }
    public List<ProductMedia> getMedia() { return media; }
    public void setMedia(List<ProductMedia> media) { this.media = media; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
