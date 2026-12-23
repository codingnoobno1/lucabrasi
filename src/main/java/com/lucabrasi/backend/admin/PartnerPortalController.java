package com.lucabrasi.backend.admin;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.domain.BrandPartner;
import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.domain.DeliveryPartner;
import com.lucabrasi.backend.service.OrderService;
import com.lucabrasi.backend.service.PartnerOperationsService;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Dedicated Web Portals for Brand Partners (/brand-partner) and Delivery Partners (/delivery-partner).
 * Main Admin users can also preview both portals directly.
 */
@Controller
public class PartnerPortalController {

    private final PartnerOperationsService partnerOpsService;
    private final OrderService orderService;
    private final AppProperties properties;

    private final com.lucabrasi.backend.service.StoreSettingsService settings;

    public PartnerPortalController(
            PartnerOperationsService partnerOpsService,
            OrderService orderService,
            AppProperties properties,
            com.lucabrasi.backend.service.StoreSettingsService settings) {
        this.settings = settings;
        this.partnerOpsService = partnerOpsService;
        this.orderService = orderService;
        this.properties = properties;
    }

    private boolean isAdmin(Authentication auth) {
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }

    // ==================== BRAND PARTNER WEB PORTAL ====================

    @GetMapping({"/brand-partner", "/brand-partner/"})
    public String brandPartnerDashboard(Authentication auth,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "ALL") String view, Model model) {
        String email = auth.getName();
        boolean admin = isAdmin(auth);
        BrandPartner profile = partnerOpsService.findBrandPartnerByEmail(email).orElse(null);

        List<CustomerOrder> orders = profile != null
                ? partnerOpsService.listOrdersForBrandPartner(profile)
                : (admin ? orderService.listAllOrders().stream().filter(o -> o.getAssignedBrandPartnerId() != null).toList() : List.of());

        model.addAttribute("isAdminPreview", admin && profile == null);
        model.addAttribute("userEmail", email);
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("partner", profile);
        model.addAttribute("metrics", profile != null ? partnerOpsService.buildBrandPartnerMetrics(profile) : null);
        long preparing = orders.stream().filter(o -> java.util.List.of("CONFIRMED", "QUALITY_CHECKED").contains(o.getFulfillmentStatus())).count();
        long ready = orders.stream().filter(o -> "PACKED".equals(o.getFulfillmentStatus())).count();
        model.addAttribute("countAll", orders.size());
        model.addAttribute("countPreparing", preparing);
        model.addAttribute("countReady", ready);
        model.addAttribute("view", view);
        model.addAttribute("orders", orders.stream().filter(o -> switch (view) {
            case "PREPARING" -> java.util.List.of("CONFIRMED", "QUALITY_CHECKED").contains(o.getFulfillmentStatus());
            case "READY" -> "PACKED".equals(o.getFulfillmentStatus());
            default -> true;
        }).toList());
        var cycle = PartnerOperationsService.SettlementCycle.current();
        model.addAttribute("cycle", cycle);
        if (profile != null) {
            var start = cycle.start().atStartOfDay(OrderService.INDIA).toInstant();
            var end = cycle.end().plusDays(1).atStartOfDay(OrderService.INDIA).toInstant();
            var statement = orders.stream().filter(o -> o.getDeliveredAt() != null && !o.getDeliveredAt().isBefore(start)
                    && o.getDeliveredAt().isBefore(end) && !"CANCELLED".equals(o.getFulfillmentStatus())).toList();
            int pct = profile.getCommissionPercent() == null ? 0 : profile.getCommissionPercent();
            model.addAttribute("statement", statement);
            model.addAttribute("statementCommission", statement.stream().mapToLong(o -> o.getTotalRupees() * pct / 100).sum());
        }
        model.addAttribute("store", settings.get());
        model.addAttribute("myCollabs", profile != null
                ? partnerOpsService.listCollabRequestsByEmail(profile.getEmail())
                : (admin ? partnerOpsService.listCollabRequests() : List.of()));
        model.addAttribute("activePolicies", partnerOpsService.listActiveRefundPolicies());
        return "portal/brand-partner";
    }

    @PostMapping("/brand-partner/orders/{id}/action")
    public String brandPartnerOrderAction(
            @PathVariable Long id,
            @RequestParam String action,
            Authentication auth,
            RedirectAttributes ra) {
        try {
            var updated = partnerOpsService.brandPartnerOrderAction(id, auth.getName(), isAdmin(auth), action);
            ra.addFlashAttribute("success", "Order " + updated.getOrderCode() + " updated (" + updated.getFulfillmentStatus() + ").");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/brand-partner";
    }

    @PostMapping("/brand-partner/collabs")
    public String brandPartnerSubmitCollab(
            @RequestParam String collabType,
            @RequestParam(required = false) String proposedBudgetOrTier,
            @RequestParam String proposalSummary,
            @RequestParam(required = false) String portfolioUrl,
            Authentication auth,
            RedirectAttributes ra) {
        String email = auth.getName();
        BrandPartner bp = partnerOpsService.findBrandPartnerByEmail(email).orElse(null);
        String name = bp != null ? bp.getContactName() : email;
        String brand = bp != null ? bp.getBusinessName() : "Luca Brasi Partner";
        String phone = bp != null ? bp.getPhone() : "";
        String city = bp != null ? bp.getCity() : "";
        var saved = partnerOpsService.submitCollabRequest(
                name, brand, email, phone, city, collabType, proposedBudgetOrTier, proposalSummary, portfolioUrl);
        ra.addFlashAttribute("success", "Submitted collaboration proposal " + saved.getRequestCode() + " to Main Admin.");
        return "redirect:/brand-partner";
    }

    // ==================== DELIVERY PARTNER WEB PORTAL ====================

    @GetMapping({"/delivery-partner", "/delivery-partner/"})
    public String deliveryPartnerDashboard(Authentication auth, Model model) {
        String email = auth.getName();
        boolean admin = isAdmin(auth);
        DeliveryPartner profile = partnerOpsService.findDeliveryPartnerByEmail(email).orElse(null);

        List<CustomerOrder> deliveries = profile != null
                ? partnerOpsService.listOrdersForDeliveryPartner(profile)
                : (admin ? orderService.listAllOrders().stream().filter(o -> o.getAssignedDeliveryPartnerId() != null).toList() : List.of());

        model.addAttribute("isAdminPreview", admin && profile == null);
        model.addAttribute("userEmail", email);
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("partner", profile);
        model.addAttribute("deliveries", deliveries);
        return "portal/delivery-partner";
    }

    @PostMapping("/delivery-partner/orders/{id}/action")
    public String deliveryPartnerOrderAction(
            @PathVariable Long id,
            @RequestParam String action,
            @RequestParam(required = false) String deliveryOtp,
            @RequestParam(required = false) String proofNote,
            @RequestParam(required = false) Integer codCollectedRupees,
            Authentication auth,
            RedirectAttributes ra) {
        try {
            var updated = partnerOpsService.deliveryPartnerOrderAction(
                    id, auth.getName(), isAdmin(auth), action, deliveryOtp, proofNote, codCollectedRupees);
            ra.addFlashAttribute("success", "Delivery " + updated.getOrderCode() + " updated to " + updated.getDeliveryStatus() + ".");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/delivery-partner";
    }
}
