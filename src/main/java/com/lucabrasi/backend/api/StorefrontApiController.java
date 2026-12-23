package com.lucabrasi.backend.api;

import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.domain.Category;
import com.lucabrasi.backend.domain.Enquiry;
import com.lucabrasi.backend.domain.Product;
import com.lucabrasi.backend.domain.ProductReview;
import com.lucabrasi.backend.domain.StoreSettings;
import com.lucabrasi.backend.service.CatalogService;
import com.lucabrasi.backend.service.CouponService;
import com.lucabrasi.backend.service.EnquiryService;
import com.lucabrasi.backend.service.OrderService;
import com.lucabrasi.backend.service.PartnerOperationsService;
import com.lucabrasi.backend.service.RazorpayGatewayService;
import com.lucabrasi.backend.service.ReviewService;
import com.lucabrasi.backend.service.StoreSettingsService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class StorefrontApiController {

    private final StoreSettingsService settingsService;
    private final CatalogService catalogService;
    private final CouponService couponService;
    private final OrderService orderService;
    private final ReviewService reviewService;
    private final EnquiryService enquiryService;
    private final PartnerOperationsService partnerOpsService;
    private final RazorpayGatewayService razorpayGatewayService;
    private final com.lucabrasi.backend.store.StoreCatalogService stores;

    public StorefrontApiController(
            StoreSettingsService settingsService,
            CatalogService catalogService,
            CouponService couponService,
            OrderService orderService,
            ReviewService reviewService,
            EnquiryService enquiryService,
            PartnerOperationsService partnerOpsService,
            RazorpayGatewayService razorpayGatewayService,com.lucabrasi.backend.store.StoreCatalogService stores) {
        this.settingsService = settingsService;
        this.catalogService = catalogService;
        this.couponService = couponService;
        this.orderService = orderService;
        this.reviewService = reviewService;
        this.enquiryService = enquiryService;
        this.partnerOpsService = partnerOpsService;
        this.razorpayGatewayService = razorpayGatewayService;
        this.stores = stores;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of(
                "status", "UP",
                "service", "lucabrasi-backend",
                "razorpayConfigured", razorpayGatewayService.isConfigured()
        );
    }

    @GetMapping("/store/config")
    public StorefrontDtos.StoreConfigDto storeConfig() {
        StoreSettings s = settingsService.get();
        return new StorefrontDtos.StoreConfigDto(
                s.getBrandName(),
                s.getAddress(),
                s.getEmail(),
                s.getWhatsappNumber(),
                s.getSupportPhone(),
                s.getSupportHours(),
                s.getActiveThemeId(),
                s.getFreeDeliveryThreshold(),
                s.getFlatDeliveryFee(),
                s.getDefaultOfferTitle(),
                razorpayGatewayService.isConfigured(),
                s.getInstagramUrl() != null ? s.getInstagramUrl() : "",
                s.getFacebookUrl() != null ? s.getFacebookUrl() : "",
                s.getLinkedinUrl() != null ? s.getLinkedinUrl() : "",
                s.getOwnerName() != null ? s.getOwnerName() : "",
                s.getOwnerTitle() != null ? s.getOwnerTitle() : "",
                s.getOwnerDescription() != null ? s.getOwnerDescription() : "",
                s.getOwnerPhotoUrl() != null ? s.getOwnerPhotoUrl() : ""
        );
    }

    @GetMapping("/categories")
    public List<StorefrontDtos.CategoryDto> categories(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return catalogService.listCategories(includeInactive).stream()
                .map(this::toCategoryDto)
                .toList();
    }

    @GetMapping("/products")
    public List<StorefrontDtos.ProductDto> products(
            @RequestParam(required = false) String store,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String sort) {
        if(store!=null&&!store.isBlank()) return stores.search(store,category,q,sort,null,null,null,null,null,0,48).items().stream().map(com.lucabrasi.backend.store.StoreCatalogService.ListingView::product).toList();
        return catalogService.listStorefrontProducts(category, q, sort).stream()
                .map(catalogService::toDto)
                .toList();
    }

    @GetMapping("/products/{slug}")
    public StorefrontDtos.ProductDetailDto productBySlug(@PathVariable String slug) {
        Product product = catalogService.getBySlug(slug);
        List<StorefrontDtos.ReviewDto> reviews = reviewService.approvedForProduct(product.getId()).stream()
                .map(this::toReviewDto)
                .toList();
        List<StorefrontDtos.ProductDto> related = catalogService.relatedProducts(product).stream()
                .map(catalogService::toDto)
                .toList();
        return new StorefrontDtos.ProductDetailDto(catalogService.toDto(product), reviews, related);
    }

    @GetMapping("/products/{slug}/reviews")
    public List<StorefrontDtos.ReviewDto> productReviews(@PathVariable String slug) {
        Product product = catalogService.getBySlug(slug);
        return reviewService.approvedForProduct(product.getId()).stream()
                .map(this::toReviewDto)
                .toList();
    }

    public record ReportReviewRequest(@jakarta.validation.constraints.Size(max = 300) String reason) { }

    @PostMapping("/products/{slug}/reviews/{id}/report")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public java.util.Map<String, String> reportReview(@PathVariable String slug, @PathVariable Long id,
            @Valid @RequestBody(required = false) ReportReviewRequest req) {
        reviewService.report(slug, id, req == null ? null : req.reason());
        return java.util.Map.of("status", "Thanks. Our team will look at this review.");
    }

    @PostMapping("/products/{slug}/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    public StorefrontDtos.ReviewDto createReview(
            @PathVariable String slug,
            @Valid @RequestBody StorefrontDtos.CreateReviewRequest req) {
        return toReviewDto(reviewService.submitReview(slug, req));
    }

    @PostMapping("/coupons/validate")
    public StorefrontDtos.ValidateCouponResponse validateCoupon(@Valid @RequestBody StorefrontDtos.ValidateCouponRequest req) {
        CouponService.ValidationResult res = couponService.validate(req.code(), req.subtotalRupees());
        return new StorefrontDtos.ValidateCouponResponse(
                res.valid(), res.code(), res.dealerName(), res.discountPercent(), res.discountAmountRupees(), res.message());
    }

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    public StorefrontDtos.CreateOrderResponse createOrder(@Valid @RequestBody StorefrontDtos.CreateOrderRequest req) {
        return orderService.createOrder(req);
    }

    @PostMapping("/payments/verify")
    public ResponseEntity<StorefrontDtos.VerifyPaymentResponse> verifyPayment(
            @Valid @RequestBody StorefrontDtos.VerifyPaymentRequest req) {
        StorefrontDtos.VerifyPaymentResponse res = orderService.verifyPayment(req);
        return ResponseEntity.status(res.verified() ? HttpStatus.OK : HttpStatus.CONFLICT).body(res);
    }

    @PostMapping("/payments/webhook")
    public ResponseEntity<Map<String, Object>> razorpayWebhook(
            @RequestBody String rawPayload,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature,
            @RequestHeader(value = "X-Razorpay-Event-Id", required = false) String eventId) {
        boolean accepted = orderService.processWebhook(rawPayload, signature, eventId);
        if (!accepted) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("accepted", false));
        }
        return ResponseEntity.ok(Map.of("accepted", true));
    }

    @GetMapping("/orders/track")
    public StorefrontDtos.OrderTrackingDto trackOrder(
            @RequestParam String orderCode,
            @RequestParam(required = false) String contact) {
        return orderService.trackOrder(orderCode, contact);
    }

    @PostMapping("/enquiries")
    @ResponseStatus(HttpStatus.CREATED)
    public StorefrontDtos.EnquiryResponse submitEnquiry(@Valid @RequestBody StorefrontDtos.CreateEnquiryRequest req) {
        Enquiry saved = enquiryService.create(req);
        return new StorefrontDtos.EnquiryResponse(
                saved.getId(),
                saved.getEnquiryType(),
                saved.getStatus(),
                "Thank you. Your enquiry (#" + saved.getId() + ") has been logged with the Luca Brasi International desk."
        );
    }

    @GetMapping("/policies/refunds")
    public List<StorefrontDtos.RefundPolicyDto> activeRefundPolicies() {
        return partnerOpsService.listActiveRefundPolicies().stream()
                .map(p -> new StorefrontDtos.RefundPolicyDto(
                        p.getPolicyCode(), p.getTitle(), p.getCategoryScope(),
                        p.getReturnWindowDays(), p.getExchangeWindowDays(),
                        p.getRefundMode(), p.getRestockingFeePercent(),
                        Boolean.TRUE.equals(p.getRequiresUnwornTags()),
                        Boolean.TRUE.equals(p.getRequiresBoxIntact()),
                        p.getConditionsText()))
                .toList();
    }

    @GetMapping("/serviceability")
    public StorefrontDtos.ServiceabilityDto checkServiceability(@RequestParam String pincode) {
        return partnerOpsService.checkLocationServiceability(pincode);
    }

    @PostMapping("/collabs")
    @ResponseStatus(HttpStatus.CREATED)
    public StorefrontDtos.CollabResponse submitCollab(@Valid @RequestBody StorefrontDtos.CreateCollabRequest req) {
        var saved = partnerOpsService.submitCollabRequest(
                req.requesterName(), req.brandOrHandle(), req.email(), req.phone(), req.city(),
                req.collabType(), req.proposedBudgetOrTier(), req.proposalSummary(), req.portfolioUrl());
        return new StorefrontDtos.CollabResponse(
                saved.getRequestCode(),
                saved.getStatus(),
                "Collaboration proposal " + saved.getRequestCode() + " received by Luca Brasi International."
        );
    }

    @PostMapping("/orders/{orderCode}/refund-request")
    @ResponseStatus(HttpStatus.CREATED)
    public StorefrontDtos.RefundRequestResponse submitRefundRequest(
            @PathVariable String orderCode,
            @Valid @RequestBody StorefrontDtos.CreateRefundRequest req) {
        var saved = partnerOpsService.submitRefundRequest(
                orderCode, req.contact(), req.requestType(), req.reason(), req.policyCode());
        return new StorefrontDtos.RefundRequestResponse(
                saved.getRefundCode(),
                saved.getOrderCode(),
                saved.getStatus(),
                saved.getApprovedRupees(),
                saved.getPolicyCode(),
                "Refund/exchange request " + saved.getRefundCode() + " logged (" + saved.getStatus() + ")."
        );
    }

    private StorefrontDtos.CategoryDto toCategoryDto(Category c) {
        return new StorefrontDtos.CategoryDto(
                c.getId(), c.getSlug(), c.getName(), c.getDescription(),
                c.getDisplayOrder(), Boolean.TRUE.equals(c.getActive()), Boolean.TRUE.equals(c.getComingSoon()));
    }

    private StorefrontDtos.ReviewDto toReviewDto(ProductReview r) {
        return new StorefrontDtos.ReviewDto(
                r.getId(), r.getReviewerName(), r.getReviewerCity(), r.getRating(),
                r.getTitle(), r.getComment(), Boolean.TRUE.equals(r.getVerifiedPurchase()), r.getCreatedAt().toString());
    }
}
