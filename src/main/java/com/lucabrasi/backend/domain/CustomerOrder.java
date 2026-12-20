package com.lucabrasi.backend.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "customer_orders")
public class CustomerOrder {
    @Column(name="inventory_state",nullable=false,length=30) private String inventoryState="NONE";
    @Column(name="reservation_expires_at") private java.time.Instant reservationExpiresAt;
    @Column(name="payment_init_state",nullable=false,length=20) private String paymentInitState="NEW";
    @Column(name="payment_init_started_at") private java.time.Instant paymentInitStartedAt;
    @Column(name="payment_init_token",length=36) private String paymentInitToken;
    public String getPaymentInitToken() {return paymentInitToken;}
    public void setPaymentInitToken(String value) {paymentInitToken=value;}
    public String getInventoryState() {return inventoryState;}
    public void setInventoryState(String value) {inventoryState=value;}
    public java.time.Instant getReservationExpiresAt() {return reservationExpiresAt;}
    public void setReservationExpiresAt(java.time.Instant value) {reservationExpiresAt=value;}
    public String getPaymentInitState() {return paymentInitState;}
    public void setPaymentInitState(String value) {paymentInitState=value;}
    public java.time.Instant getPaymentInitStartedAt() {return paymentInitStartedAt;}
    public void setPaymentInitStartedAt(java.time.Instant value) {paymentInitStartedAt=value;}

    @Column(name="store_id") private Long storeId;
    @Column(name="store_deal_version") private Integer storeDealVersion;
    @Column(name="store_name",length=160) private String storeName;
    @Column(name="commission_percent") private Integer commissionPercent;
    public Long getStoreId() { return storeId; }
    public void setStoreId(Long value) { storeId=value; }
    public Integer getStoreDealVersion() { return storeDealVersion; }
    public void setStoreDealVersion(Integer value) { storeDealVersion=value; }
    public String getStoreName() { return storeName; }
    public void setStoreName(String value) { storeName=value; }
    public Integer getCommissionPercent() { return commissionPercent; }
    public void setCommissionPercent(Integer value) { commissionPercent=value; }
    public boolean hasStockShortage() {
        if("RECOVERY_REQUIRED".equals(inventoryState)) return true;
        return !"NOT_TRACKED".equals(stockState) && !"CANCELLED".equals(fulfillmentStatus) && "PAID".equals(paymentStatus)
                && items.stream().anyMatch(i->i.getAllocatedQuantity()<i.getQuantity());
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_account_id")
    private Long customerAccountId;

    public Long getCustomerAccountId() { return customerAccountId; }
    public void setCustomerAccountId(Long customerAccountId) { this.customerAccountId = customerAccountId; }

    @Column(name = "order_code", nullable = false, unique = true, length = 40)
    private String orderCode;

    @Column(name = "idempotency_key", unique = true, length = 80)
    private String idempotencyKey;

    @Column(nullable = false, length = 10)
    private String currency = "INR";

    @Column(name = "customer_name", nullable = false, length = 150)
    private String customerName;

    @Column(name = "customer_email", nullable = false, length = 180)
    private String customerEmail;

    @Column(name = "customer_phone", nullable = false, length = 30)
    private String customerPhone;

    @Column(name = "shipping_address", nullable = false, columnDefinition = "TEXT")
    private String shippingAddress;

    @Column(nullable = false, length = 100)
    private String city;

    @Column(length = 100)
    private String state;

    @Column(nullable = false, length = 10)
    private String pincode;

    @Column(name = "payment_method", nullable = false, length = 20)
    private String paymentMethod = "UPI";

    @Column(name = "payment_status", nullable = false, length = 30)
    private String paymentStatus = "PENDING";

    @Column(name = "fulfillment_status", nullable = false, length = 30)
    private String fulfillmentStatus = "CONFIRMED";

    @Column(name = "subtotal_paise", nullable = false)
    private Long subtotalPaise = 0L;

    @Column(name = "discount_paise", nullable = false)
    private Long discountPaise = 0L;

    @Column(name = "delivery_paise", nullable = false)
    private Long deliveryPaise = 0L;

    @Column(name = "total_paise", nullable = false)
    private Long totalPaise = 0L;

    @Column(name = "coupon_code", length = 40)
    private String couponCode;

    @Column(name = "razorpay_order_id", length = 80)
    private String razorpayOrderId;

    @Column(name = "razorpay_payment_id", length = 80)
    private String razorpayPaymentId;

    @Column(name = "payment_provider", nullable = false, length = 16)
    private String paymentProvider = "RAZORPAY";
    @Column(name = "provider_order_id", length = 80)
    private String providerOrderId;
    @Column(name = "provider_payment_id", length = 80)
    private String providerPaymentId;

    @Column(name = "courier_name", length = 100)
    private String courierName;

    @Column(name = "tracking_number", length = 100)
    private String trackingNumber;

    @Column(name = "tracking_url", length = 500)
    private String trackingUrl;

    /** Written only by the claim/release queries, so an ordinary save cannot undo them. */
    @Column(name = "stock_state", nullable = false, updatable = false, length = 16)
    private String stockState = "PENDING";

    @Column(name = "delivery_otp_attempts", nullable = false)
    private Integer deliveryOtpAttempts = 0;

    @Column(name = "acceptance_status", nullable = false, length = 30)
    private String acceptanceStatus = "PENDING_ACCEPTANCE";

    @Column(name = "accepted_by", length = 180)
    private String acceptedBy;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @Column(name = "rejection_reason", length = 300)
    private String rejectionReason;

    @Column(name = "assigned_brand_partner_id")
    private Long assignedBrandPartnerId;

    @Column(name = "assigned_delivery_partner_id")
    private Long assignedDeliveryPartnerId;

    @Column(name = "delivery_status", nullable = false, length = 30)
    private String deliveryStatus = "UNASSIGNED";

    @Column(name = "delivery_otp", length = 10)
    private String deliveryOtp;

    @Column(name = "delivery_proof_note", length = 500)
    private String deliveryProofNote;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "cod_collected_paise", nullable = false)
    private Long codCollectedPaise = 0L;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    private List<OrderItem> items = new ArrayList<>();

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

    public long getTotalRupees() { return totalPaise / 100L; }
    public long getSubtotalRupees() { return subtotalPaise / 100L; }
    public long getDiscountRupees() { return discountPaise / 100L; }
    public long getDeliveryRupees() { return deliveryPaise / 100L; }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getOrderCode() { return orderCode; }
    public void setOrderCode(String orderCode) { this.orderCode = orderCode; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public String getCustomerName() { return customerName; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }
    public String getCustomerEmail() { return customerEmail; }
    public void setCustomerEmail(String customerEmail) { this.customerEmail = customerEmail; }
    public String getCustomerPhone() { return customerPhone; }
    public void setCustomerPhone(String customerPhone) { this.customerPhone = customerPhone; }
    public String getShippingAddress() { return shippingAddress; }
    public void setShippingAddress(String shippingAddress) { this.shippingAddress = shippingAddress; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public String getPincode() { return pincode; }
    public void setPincode(String pincode) { this.pincode = pincode; }
    public String getPaymentMethod() { return paymentMethod; }
    public void setPaymentMethod(String paymentMethod) { this.paymentMethod = paymentMethod; }
    public String getPaymentStatus() { return paymentStatus; }
    public void setPaymentStatus(String paymentStatus) { this.paymentStatus = paymentStatus; }
    public String getFulfillmentStatus() { return fulfillmentStatus; }
    public void setFulfillmentStatus(String fulfillmentStatus) { this.fulfillmentStatus = fulfillmentStatus; }
    public Long getSubtotalPaise() { return subtotalPaise; }
    public void setSubtotalPaise(Long subtotalPaise) { this.subtotalPaise = subtotalPaise; }
    public Long getDiscountPaise() { return discountPaise; }
    public void setDiscountPaise(Long discountPaise) { this.discountPaise = discountPaise; }
    public Long getDeliveryPaise() { return deliveryPaise; }
    public void setDeliveryPaise(Long deliveryPaise) { this.deliveryPaise = deliveryPaise; }
    public Long getTotalPaise() { return totalPaise; }
    public void setTotalPaise(Long totalPaise) { this.totalPaise = totalPaise; }
    public String getCouponCode() { return couponCode; }
    public void setCouponCode(String couponCode) { this.couponCode = couponCode; }
    public String getRazorpayOrderId() { return razorpayOrderId; }
    public void setRazorpayOrderId(String razorpayOrderId) { this.razorpayOrderId = razorpayOrderId; }
    public String getRazorpayPaymentId() { return razorpayPaymentId; }
    public void setRazorpayPaymentId(String razorpayPaymentId) { this.razorpayPaymentId = razorpayPaymentId; }
    public String getPaymentProvider() { return paymentProvider; }
    public void setPaymentProvider(String paymentProvider) { this.paymentProvider = paymentProvider; }
    public String getProviderOrderId() { return "RAZORPAY".equals(paymentProvider) ? razorpayOrderId : providerOrderId; }
    public void setProviderOrderId(String providerOrderId) { this.providerOrderId = providerOrderId; }
    public String getProviderPaymentId() { return "RAZORPAY".equals(paymentProvider) ? razorpayPaymentId : providerPaymentId; }
    public void setProviderPaymentId(String providerPaymentId) { this.providerPaymentId = providerPaymentId; }
    public String getCourierName() { return courierName; }
    public void setCourierName(String courierName) { this.courierName = courierName; }
    public String getTrackingNumber() { return trackingNumber; }
    public void setTrackingNumber(String trackingNumber) { this.trackingNumber = trackingNumber; }
    public String getTrackingUrl() { return trackingUrl; }
    public void setTrackingUrl(String trackingUrl) { this.trackingUrl = trackingUrl; }
    public String getAcceptanceStatus() { return acceptanceStatus; }
    public void setAcceptanceStatus(String acceptanceStatus) { this.acceptanceStatus = acceptanceStatus; }
    public String getAcceptedBy() { return acceptedBy; }
    public void setAcceptedBy(String acceptedBy) { this.acceptedBy = acceptedBy; }
    public Instant getAcceptedAt() { return acceptedAt; }
    public void setAcceptedAt(Instant acceptedAt) { this.acceptedAt = acceptedAt; }
    public String getRejectionReason() { return rejectionReason; }
    public void setRejectionReason(String rejectionReason) { this.rejectionReason = rejectionReason; }
    public Long getAssignedBrandPartnerId() { return assignedBrandPartnerId; }
    public void setAssignedBrandPartnerId(Long assignedBrandPartnerId) { this.assignedBrandPartnerId = assignedBrandPartnerId; }
    public Long getAssignedDeliveryPartnerId() { return assignedDeliveryPartnerId; }
    public void setAssignedDeliveryPartnerId(Long assignedDeliveryPartnerId) { this.assignedDeliveryPartnerId = assignedDeliveryPartnerId; }
    public String getDeliveryStatus() { return deliveryStatus; }
    public void setDeliveryStatus(String deliveryStatus) { this.deliveryStatus = deliveryStatus; }
    public String getStockState() { return stockState; }
    public int getDeliveryOtpAttempts() { return deliveryOtpAttempts == null ? 0 : deliveryOtpAttempts; }
    public void setDeliveryOtpAttempts(int deliveryOtpAttempts) { this.deliveryOtpAttempts = deliveryOtpAttempts; }
    public String getDeliveryOtp() { return deliveryOtp; }
    public void setDeliveryOtp(String deliveryOtp) { this.deliveryOtp = deliveryOtp; }
    public String getDeliveryProofNote() { return deliveryProofNote; }
    public void setDeliveryProofNote(String deliveryProofNote) { this.deliveryProofNote = deliveryProofNote; }
    public Instant getDeliveredAt() { return deliveredAt; }
    public void setDeliveredAt(Instant deliveredAt) { this.deliveredAt = deliveredAt; }
    public Long getCodCollectedPaise() { return codCollectedPaise; }
    public void setCodCollectedPaise(Long codCollectedPaise) { this.codCollectedPaise = codCollectedPaise; }
    public long getCodCollectedRupees() { return (codCollectedPaise == null ? 0L : codCollectedPaise) / 100L; }
    public List<OrderItem> getItems() { return items; }
    public void setItems(List<OrderItem> items) { this.items = items; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
