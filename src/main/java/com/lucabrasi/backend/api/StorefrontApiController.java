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
    private final RazorpayGatewayService razorpayGatewayService;

    public StorefrontApiController(
            StoreSettingsService settingsService,
            CatalogService catalogService,
            CouponService couponService,
            OrderService orderService,
            ReviewService reviewService,
            EnquiryService enquiryService,
            RazorpayGatewayService razorpayGatewayService) {
        this.settingsService = settingsService;
        this.catalogService = catalogService;
        this.couponService = couponService;
        this.orderService = orderService;
        this.reviewService = reviewService;
        this.enquiryService = enquiryService;
        this.razorpayGatewayService = razorpayGatewayService;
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
                razorpayGatewayService.isConfigured()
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
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String sort) {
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
