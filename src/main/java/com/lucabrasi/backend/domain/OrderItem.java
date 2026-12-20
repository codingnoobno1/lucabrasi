package com.lucabrasi.backend.domain;

import jakarta.persistence.*;

@Entity
@Table(name = "order_items")
public class OrderItem {
    @Column(name="variant_id") private Long variantId;
    @Column(name="variant_sku",length=80) private String variantSku;
    public Long getVariantId() {return variantId;}
    public void setVariantId(Long value) {variantId=value;}
    public String getVariantSku() {return variantSku;}
    public void setVariantSku(String value) {variantSku=value;}

    @Column(name="listing_id") private Long listingId;
    @Column(name="allocated_quantity",nullable=false) private int allocatedQuantity;
    public Long getListingId() { return listingId; }
    public void setListingId(Long value) { listingId=value; }
    public int getAllocatedQuantity() { return allocatedQuantity; }
    public void setAllocatedQuantity(int value) { allocatedQuantity=value; }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private CustomerOrder order;

    @Column(name = "product_id")
    private Long productId;

    @Column(name = "product_sku", nullable = false, length = 40)
    private String productSku;

    @Column(name = "product_name", nullable = false, length = 180)
    private String productName;

    @Column(name = "product_slug", nullable = false, length = 140)
    private String productSlug;

    @Column(name = "product_image", length = 500)
    private String productImage;

    @Column(nullable = false, length = 30)
    private String size;

    @Column(nullable = false, length = 60)
    private String colour;

    @Column(nullable = false)
    private Integer quantity;

    @Column(name = "unit_price_paise", nullable = false)
    private Long unitPricePaise;

    @Column(name = "mrp_paise", nullable = false)
    private Long mrpPaise;

    public long getLineTotalRupees() { return (unitPricePaise * quantity) / 100L; }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public CustomerOrder getOrder() { return order; }
    public void setOrder(CustomerOrder order) { this.order = order; }
    public Long getProductId() { return productId; }
    public void setProductId(Long productId) { this.productId = productId; }
    public String getProductSku() { return productSku; }
    public void setProductSku(String productSku) { this.productSku = productSku; }
    public String getProductName() { return productName; }
    public void setProductName(String productName) { this.productName = productName; }
    public String getProductSlug() { return productSlug; }
    public void setProductSlug(String productSlug) { this.productSlug = productSlug; }
    public String getProductImage() { return productImage; }
    public void setProductImage(String productImage) { this.productImage = productImage; }
    public String getSize() { return size; }
    public void setSize(String size) { this.size = size; }
    public String getColour() { return colour; }
    public void setColour(String colour) { this.colour = colour; }
    public Integer getQuantity() { return quantity; }
    public void setQuantity(Integer quantity) { this.quantity = quantity; }
    public Long getUnitPricePaise() { return unitPricePaise; }
    public void setUnitPricePaise(Long unitPricePaise) { this.unitPricePaise = unitPricePaise; }
    public Long getMrpPaise() { return mrpPaise; }
    public void setMrpPaise(Long mrpPaise) { this.mrpPaise = mrpPaise; }
}
