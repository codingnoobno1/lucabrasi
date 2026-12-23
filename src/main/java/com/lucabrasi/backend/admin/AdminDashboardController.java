package com.lucabrasi.backend.admin;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.repository.*;
import com.lucabrasi.backend.service.StoreSettingsService;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping("/admin")
public class AdminDashboardController {

    private final ProductRepository productRepository;
    private final CustomerOrderRepository orderRepository;
    private final DealerCouponRepository couponRepository;
    private final EnquiryRepository enquiryRepository;
    private final ProductReviewRepository reviewRepository;
    private final BrandPartnerRepository brandPartnerRepository;
    private final DeliveryPartnerRepository deliveryPartnerRepository;
    private final CollabRequestRepository collabRequestRepository;
    private final RefundRequestRepository refundRequestRepository;
    private final StoreSettingsService settingsService;
    private final AppProperties properties;

    public AdminDashboardController(
            ProductRepository productRepository,
            CustomerOrderRepository orderRepository,
            DealerCouponRepository couponRepository,
            EnquiryRepository enquiryRepository,
            ProductReviewRepository reviewRepository,
            BrandPartnerRepository brandPartnerRepository,
            DeliveryPartnerRepository deliveryPartnerRepository,
            CollabRequestRepository collabRequestRepository,
            RefundRequestRepository refundRequestRepository,
            StoreSettingsService settingsService,
            AppProperties properties) {
        this.productRepository = productRepository;
        this.orderRepository = orderRepository;
        this.couponRepository = couponRepository;
        this.enquiryRepository = enquiryRepository;
        this.reviewRepository = reviewRepository;
        this.brandPartnerRepository = brandPartnerRepository;
        this.deliveryPartnerRepository = deliveryPartnerRepository;
        this.collabRequestRepository = collabRequestRepository;
        this.refundRequestRepository = refundRequestRepository;
        this.settingsService = settingsService;
        this.properties = properties;
    }

    @GetMapping("/login")
    public String login() {
        return "admin/login";
    }

    @GetMapping({"", "/"})
    public String dashboard(@org.springframework.web.bind.annotation.RequestParam(required = false)
            @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate day,
            Model model) {
        long revenueRupees = orderRepository.sumPaidRevenuePaise() / 100L;
        var stageCounts = orderRepository.countFulfillmentStages().stream().collect(Collectors.toMap(
                CustomerOrderRepository.FulfillmentCount::getStatus, CustomerOrderRepository.FulfillmentCount::getTotal));
        var stages = List.of(
                new FulfillmentStage("CONFIRMED", "Confirmed", stageCounts.getOrDefault("CONFIRMED", 0L)),
                new FulfillmentStage("QUALITY_CHECKED", "Quality checked", stageCounts.getOrDefault("QUALITY_CHECKED", 0L)),
                new FulfillmentStage("PACKED", "Packed", stageCounts.getOrDefault("PACKED", 0L)),
                new FulfillmentStage("SHIPPED", "Shipped", stageCounts.getOrDefault("SHIPPED", 0L)),
                new FulfillmentStage("IN_TRANSIT", "In transit", stageCounts.getOrDefault("IN_TRANSIT", 0L)),
                new FulfillmentStage("DELIVERED", "Delivered", stageCounts.getOrDefault("DELIVERED", 0L)));
        model.addAttribute("activePage", "dashboard");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("settings", settingsService.get());
        model.addAttribute("revenueRupees", revenueRupees);
        model.addAttribute("totalOrders", orderRepository.count());
        model.addAttribute("readyOrders", stageCounts.getOrDefault("PACKED", 0L));
        model.addAttribute("fulfillmentStages", stages);
        model.addAttribute("paidOrders", orderRepository.countByPaymentStatus("PAID"));
        model.addAttribute("pendingAcceptanceOrders", orderRepository.countByAcceptanceStatus("PENDING_ACCEPTANCE"));
        model.addAttribute("totalProducts", productRepository.count());
        model.addAttribute("activeCoupons", couponRepository.countByActiveTrue());
        model.addAttribute("totalCoupons", couponRepository.count());
        model.addAttribute("newEnquiries", enquiryRepository.countByStatus("NEW"));
        model.addAttribute("pendingReviews", reviewRepository.countByApprovedFalse());
        model.addAttribute("activeBrandPartners", brandPartnerRepository.countByStatus("APPROVED"));
        model.addAttribute("activeDeliveryPartners", deliveryPartnerRepository.countByActiveTrue());
        model.addAttribute("pendingCollabs", collabRequestRepository.countByStatus("PENDING"));
        model.addAttribute("pendingRefunds", refundRequestRepository.countByStatus("REQUESTED"));
        model.addAttribute("recentOrders", orderRepository.findTop8ByOrderByCreatedAtDesc());
        model.addAttribute("lowStockProducts", productRepository.findByStockQuantityLessThanEqualOrderByStockQuantityAsc(15));
        model.addAttribute("razorpayConfigured", properties.getRazorpay().isConfigured());
        model.addAttribute("paymentConfigured", properties.getRazorpay().isConfigured() || properties.getPaytm().isConfigured());
        java.time.LocalDate today = java.time.LocalDate.now(com.lucabrasi.backend.service.OrderService.INDIA);
        java.time.LocalDate shown = day == null || day.isAfter(today) ? today : day;
        model.addAttribute("day", shown);
        model.addAttribute("isToday", shown.equals(today));
        if (metrics != null) model.addAttribute("ops", metrics.overview(shown));
        if (activity != null) model.addAttribute("latestActivity", activity.latest());
        return "admin/dashboard";
    }

    private com.lucabrasi.backend.service.OpsMetricsService metrics;
    private com.lucabrasi.backend.service.ActivityService activity;

    @org.springframework.beans.factory.annotation.Autowired
    void setMetrics(com.lucabrasi.backend.service.OpsMetricsService metrics) { this.metrics = metrics; }

    @org.springframework.beans.factory.annotation.Autowired
    void setActivity(com.lucabrasi.backend.service.ActivityService activity) { this.activity = activity; }

    public record FulfillmentStage(String status, String label, long count) { }
}
