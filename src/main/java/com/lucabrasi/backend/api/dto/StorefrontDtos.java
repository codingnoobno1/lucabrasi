package com.lucabrasi.backend.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

public final class StorefrontDtos {

    private StorefrontDtos() {}

    public record StoreConfigDto(
            String brandName,
            String address,
            String email,
            String whatsappNumber,
            String supportPhone,
            String supportHours,
            String activeThemeId,
            int freeDeliveryThreshold,
            int flatDeliveryFee,
            String defaultOfferTitle,
            boolean razorpayConfigured,
            String instagramUrl,
            String facebookUrl,
            String linkedinUrl,
            String ownerName,
            String ownerTitle,
            String ownerDescription,
            String ownerPhotoUrl
    ) {}

    public record CategoryDto(
            Long id,
            String slug,
            String name,
            String description,
            int displayOrder,
            boolean active,
            boolean comingSoon
    ) {}

    public record ColourDto(String name, String hex) {}

    public record SpecDto(String label, String value) {}

    public record ProductDto(
            Long id,
            String skuCode,
            String slug,
            String name,
            String category,
            String categorySlug,
            String description,
            int mrp,
            int price,
            int discountPercent,
            String offer,
            String badge,
            String image,
            List<String> gallery,
            String videoUrl,
            List<String> sizes,
            List<ColourDto> colours,
            List<SpecDto> specifications,
            String material,
            String care,
            int stockQuantity,
            double rating,
            int reviewCount,
            boolean featured,
            String inventoryStatus,
            boolean demo,
            List<com.lucabrasi.backend.inventory.InventoryService.PublicVariant> variants
    ) {}

    public record ReviewDto(
            Long id,
            String reviewerName,
            String reviewerCity,
            int rating,
            String title,
            String comment,
            boolean verifiedPurchase,
            String createdAt
    ) {}

    public record ProductDetailDto(
            ProductDto product,
            List<ReviewDto> reviews,
            List<ProductDto> relatedProducts
    ) {}

    public record CreateReviewRequest(
            @NotBlank @Size(max = 120) String reviewerName,
            @Size(max = 100) String reviewerCity,
            @Min(1) @Max(5) int rating,
            @Size(max = 160) String title,
            @NotBlank @Size(min = 5, max = 1500) String comment
    ) {}

    public record ValidateCouponRequest(
            @NotBlank String code,
            @Min(0) int subtotalRupees
    ) {}

    public record ValidateCouponResponse(
            boolean valid,
            String code,
            String dealerName,
            int discountPercent,
            int discountAmountRupees,
            String message
    ) {}

    public record OrderItemRequest(
            @NotBlank String productSlug,
            @NotBlank String size,
            @NotBlank String colour,
            @Min(1) @Max(20) int quantity,
            Long listingId,
            Long variantId
    ) {
        public OrderItemRequest(String productSlug,String size,String colour,int quantity) {
            this(productSlug,size,colour,quantity,null,null);
        }
        public OrderItemRequest(String productSlug,String size,String colour,int quantity,Long listingId) {this(productSlug,size,colour,quantity,listingId,null);}
    }

    public record CreateOrderRequest(
            @NotBlank @Size(max = 150) String customerName,
            @NotBlank @Email String customerEmail,
            @NotBlank @Size(min = 8, max = 20) String customerPhone,
            @NotBlank @Size(min = 5, max = 500) String shippingAddress,
            @NotBlank @Size(max = 100) String city,
            @Size(max = 100) String state,
            @NotBlank @Pattern(regexp = "^[1-9][0-9]{5}$", message = "Enter a valid 6-digit Indian PIN code") String pincode,
            String paymentMethod,
            String couponCode,
            @Size(max = 80) String idempotencyKey,
            @NotEmpty @Size(max=20) @Valid List<OrderItemRequest> items,
            @Pattern(regexp = "RAZORPAY|PAYTM") String paymentProvider
    ) {}

    public record CreateOrderResponse(
            String orderCode,
            boolean paymentConfigured,
            String keyId,
            String razorpayOrderId,
            long amountPaise,
            String currency,
            long subtotalRupees,
            long discountRupees,
            long deliveryRupees,
            long totalRupees,
            String couponCode,
            String message,
            String paymentProvider,
            String paymentStatus,
            com.lucabrasi.backend.payments.PaymentDtos.PaytmCheckout paytm,
            String inventoryState,
            String reservationExpiresAt
    ) {}

    public record VerifyPaymentRequest(
            @NotBlank String razorpayOrderId,
            @NotBlank String razorpayPaymentId,
            @NotBlank String razorpaySignature
    ) {}

    public record VerifyPaymentResponse(
            boolean verified,
            String orderCode,
            String paymentStatus,
            String message,
            String inventoryState
    ) {
        public VerifyPaymentResponse(boolean verified,String orderCode,String paymentStatus,String message) {this(verified,orderCode,paymentStatus,message,null);}
    }

    public record TrackingMilestoneDto(
            String number,
            String title,
            String detail,
            boolean completed
    ) {}

    public record OrderTrackingDto(
            String orderCode,
            String customerName,
            String city,
            String pincode,
            String paymentStatus,
            String fulfillmentStatus,
            long totalRupees,
            String courierName,
            String trackingNumber,
            String trackingUrl,
            String createdAt,
            List<TrackingMilestoneDto> milestones
    ) {}

    public record CreateEnquiryRequest(
            @NotBlank String enquiryType,
            @NotBlank @Size(max = 150) String name,
            @NotBlank @Email String email,
            @NotBlank @Size(min = 7, max = 25) String phone,
            @Size(max = 180) String company,
            @Size(max = 150) String location,
            @Size(max = 150) String interest,
            @Size(max = 80) String investmentTier,
            @NotBlank @Size(min = 5, max = 2500) String message
    ) {}

    public record EnquiryResponse(
            Long id,
            String enquiryType,
            String status,
            String message
    ) {}

    public record CreateCollabRequest(
            @NotBlank @Size(max = 140) String requesterName,
            @NotBlank @Size(max = 160) String brandOrHandle,
            @NotBlank @Email String email,
            @Size(max = 30) String phone,
            @Size(max = 100) String city,
            @Size(max = 50) String collabType,
            @Size(max = 120) String proposedBudgetOrTier,
            @NotBlank @Size(min = 10, max = 2500) String proposalSummary,
            @Size(max = 500) String portfolioUrl
    ) {}

    public record CollabResponse(
            String requestCode,
            String status,
            String message
    ) {}

    public record RefundPolicyDto(
            String policyCode,
            String title,
            String categoryScope,
            int returnWindowDays,
            int exchangeWindowDays,
            String refundMode,
            int restockingFeePercent,
            boolean requiresUnwornTags,
            boolean requiresBoxIntact,
            String conditionsText
    ) {}

    public record CreateRefundRequest(
            @NotBlank String contact,
            String requestType,
            @NotBlank @Size(min = 5, max = 1500) String reason,
            String policyCode
    ) {}

    public record RefundRequestResponse(
            String refundCode,
            String orderCode,
            String status,
            long approvedRupees,
            String policyCode,
            String message
    ) {}

    public record ServiceabilityDto(
            String pincode,
            boolean serviceable,
            boolean localExpressDelivery,
            boolean partialCodAvailable,
            String estimatedDeliveryMessage,
            List<String> deliveryPartners,
            List<String> nearbyBrandPartners
    ) {}
}
