package com.lucabrasi.backend.admin;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.repository.DealerCouponRepository;
import com.lucabrasi.backend.service.PartnerOperationsService;
import java.security.Principal;
import java.util.List;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin")
public class AdminPartnersAndPoliciesController {
    private final com.lucabrasi.backend.service.ActivityService activity;
    private com.lucabrasi.backend.service.PinSettingsService pinSettings;

    @org.springframework.beans.factory.annotation.Autowired
    void setPinSettings(com.lucabrasi.backend.service.PinSettingsService pinSettings) { this.pinSettings = pinSettings; }

    private static final List<String> BRAND_TIERS = List.of("STARTER_35K", "PREFERRED_60K", "DISTRIBUTOR_150K", "BRAND_COLLAB");
    private static final List<String> VEHICLE_TYPES = List.of("BIKE", "VAN", "COURIER_HUB");
    private static final List<String> COLLAB_TYPES = List.of("BRAND_PARTNERSHIP", "INFLUENCER_STYLE", "CORPORATE_GIFTING", "RETAIL_SHOWROOM", "EVENT_SPONSORSHIP");
    private static final List<String> COLLAB_STATUSES = List.of("PENDING", "IN_DISCUSSION", "ACCEPTED", "REJECTED", "COMPLETED");
    private static final List<String> POLICY_SCOPES = List.of("ALL", "FOOTWEAR", "SHIRTS_BLAZERS", "INNERWEAR_VESTS", "B2B_BULK");
    private static final List<String> REFUND_MODES = List.of("ORIGINAL_PAYMENT", "STORE_CREDIT", "EXCHANGE_ONLY", "NON_RETURNABLE");
    private static final List<String> REFUND_STATUSES = List.of("REQUESTED", "APPROVED", "PICKUP_ASSIGNED", "REFUNDED", "REJECTED");

    private final PartnerOperationsService partnerOpsService;
    private final DealerCouponRepository couponRepository;
    private final AppProperties properties;

    public AdminPartnersAndPoliciesController(
            PartnerOperationsService partnerOpsService,
            DealerCouponRepository couponRepository,
            AppProperties properties,
            com.lucabrasi.backend.service.ActivityService activity) {
        this.activity = activity;
        this.partnerOpsService = partnerOpsService;
        this.couponRepository = couponRepository;
        this.properties = properties;
    }

    // ==================== BRAND PARTNERS ====================

    @GetMapping("/brand-partners")
    public String brandPartners(@RequestParam(required = false) Long edit, Model model) {
        if (edit != null) model.addAttribute("editPartner", partnerOpsService.listBrandPartners().stream()
                .filter(p -> p.getId().equals(edit)).findFirst().orElse(null));
        model.addAttribute("activity", activity.recent(com.lucabrasi.backend.service.ActivityService.BRAND_PARTNER));
        var all = partnerOpsService.listBrandPartners();
        model.addAttribute("performance", partnerOpsService.partnerPerformance());
        model.addAttribute("cycle", PartnerOperationsService.SettlementCycle.current());
        model.addAttribute("countApproved", all.stream().filter(p -> "APPROVED".equals(p.getStatus())).count());
        model.addAttribute("countSuspended", all.stream().filter(p -> "SUSPENDED".equals(p.getStatus())).count());
        model.addAttribute("countAwaiting", all.stream().filter(p -> !"APPROVED".equals(p.getStatus()) && !"SUSPENDED".equals(p.getStatus())).count());
        if (pinSettings != null) model.addAttribute("coverageGaps", pinSettings.directory(partnerOpsService).stream()
                .filter(r -> r.orders() > 0 && r.hubs().isEmpty() && r.riders().isEmpty() && !r.paused()).count());
        model.addAttribute("activePage", "brand-partners");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("partners", partnerOpsService.listBrandPartners());
        model.addAttribute("tiers", BRAND_TIERS);
        model.addAttribute("coupons", couponRepository.findAllByOrderByIdAsc());
        return "admin/brand-partners";
    }

    @PostMapping("/brand-partners/save")
    public String saveBrandPartner(
            @RequestParam(required = false) Long id,
            @RequestParam String businessName,
            @RequestParam String contactName,
            @RequestParam String email,
            @RequestParam String phone,
            @RequestParam String city,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String pincode,
            @RequestParam(defaultValue = "STARTER_35K") String tier,
            @RequestParam(required = false) String couponCode,
            @RequestParam(defaultValue = "10") int commissionPercent,
            @RequestParam(required = false) String serviceablePincodes,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String notes,
            @RequestParam(required = false) String portalPassword,
            RedirectAttributes ra) {
        try {
            var saved = partnerOpsService.saveBrandPartner(
                    id, businessName, contactName, email, phone, city, state, pincode,
                    tier, couponCode, commissionPercent, serviceablePincodes, status, notes, portalPassword);
            String loginHint = (portalPassword != null && !portalPassword.isBlank())
                    ? " Portal login active at /admin/login (redirects to /brand-partner)." : "";
            ra.addFlashAttribute("success", "Saved Brand Partner " + saved.getBusinessName() + " (" + saved.getPartnerCode() + ")." + loginHint);
        } catch (Exception ex) {
            ra.addFlashAttribute("error", "Could not save Brand Partner: " + ex.getMessage());
        }
        return "redirect:/admin/brand-partners";
    }

    @PostMapping("/brand-partners/{id}/status")
    public String updateBrandPartnerStatus(@PathVariable Long id, @RequestParam String status, RedirectAttributes ra) {
        var saved = partnerOpsService.updateBrandPartnerStatus(id, status);
        ra.addFlashAttribute("success", "Brand Partner " + saved.getPartnerCode() + " marked " + saved.getStatus() + ".");
        return "redirect:/admin/brand-partners";
    }

    // ==================== DELIVERY PARTNERS ====================

    @GetMapping("/delivery-partners")
    public String deliveryPartners(@RequestParam(required = false) Long edit, Model model) {
        if (edit != null) model.addAttribute("editPartner", partnerOpsService.listDeliveryPartners().stream()
                .filter(p -> p.getId().equals(edit)).findFirst().orElse(null));
        model.addAttribute("activity", activity.recent(com.lucabrasi.backend.service.ActivityService.RIDER));
        var riders = partnerOpsService.listDeliveryPartners();
        var load = partnerOpsService.riderWorkloads();
        model.addAttribute("workloads", load);
        model.addAttribute("settlements", partnerOpsService.recentSettlements(null));
        model.addAttribute("ridersActive", riders.stream().filter(r -> Boolean.TRUE.equals(r.getActive())).count());
        model.addAttribute("ridersPaused", riders.stream().filter(r -> !Boolean.TRUE.equals(r.getActive())).count());
        model.addAttribute("ridersBusy", riders.stream().filter(r -> load.getOrDefault(r.getId(), 0L) > 0).count());
        model.addAttribute("cashAwaiting", riders.stream().mapToLong(r -> r.getCodCollectedRupees() == null ? 0 : r.getCodCollectedRupees()).sum());
        model.addAttribute("activePage", "delivery-partners");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("partners", partnerOpsService.listDeliveryPartners());
        model.addAttribute("vehicleTypes", VEHICLE_TYPES);
        return "admin/delivery-partners";
    }

    @PostMapping("/delivery-partners/save")
    public String saveDeliveryPartner(
            @RequestParam(required = false) Long id,
            @RequestParam String fullName,
            @RequestParam String email,
            @RequestParam String phone,
            @RequestParam(defaultValue = "BIKE") String vehicleType,
            @RequestParam String hubCity,
            @RequestParam(required = false) String serviceablePincodes,
            @RequestParam(defaultValue = "25000") int codLimitRupees,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) String notes,
            @RequestParam(required = false) String portalPassword,
            @RequestParam(defaultValue = "5") int maxActiveOrders,
            RedirectAttributes ra) {
        try {
            var saved = partnerOpsService.saveDeliveryPartner(
                    id, fullName, email, phone, vehicleType, hubCity,
                    serviceablePincodes, codLimitRupees, active, notes, portalPassword);
            saved = partnerOpsService.setRiderCapacity(saved.getId(), maxActiveOrders);
            String loginHint = (portalPassword != null && !portalPassword.isBlank())
                    ? " Rider login active at /admin/login (redirects to /delivery-partner)." : "";
            ra.addFlashAttribute("success", "Saved Delivery Partner " + saved.getFullName() + " (" + saved.getPartnerCode() + ")." + loginHint);
        } catch (Exception ex) {
            ra.addFlashAttribute("error", "Could not save Delivery Partner: " + ex.getMessage());
        }
        return "redirect:/admin/delivery-partners";
    }

    @PostMapping("/delivery-partners/{id}/toggle")
    public String toggleDeliveryPartner(@PathVariable Long id, RedirectAttributes ra) {
        var saved = partnerOpsService.toggleDeliveryPartner(id);
        ra.addFlashAttribute("success", "Delivery Partner " + saved.getPartnerCode() + " is now " + (Boolean.TRUE.equals(saved.getActive()) ? "ACTIVE" : "INACTIVE") + ".");
        return "redirect:/admin/delivery-partners";
    }

    @PostMapping("/delivery-partners/{id}/settle-cod")
    public String settleDeliveryCod(@PathVariable Long id, @RequestParam(required = false) Integer amountRupees,
            @RequestParam(required = false) String note, RedirectAttributes ra) {
        try {
            var saved = partnerOpsService.settleDeliveryPartnerCod(id, amountRupees, note);
            ra.addFlashAttribute("success", "Recorded cash from " + saved.getFullName() + ". Still held: ₹" + saved.getCodCollectedRupees() + ".");
        } catch (IllegalArgumentException ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/delivery-partners";
    }

    // ==================== COLLAB REQUESTS ====================

    @GetMapping("/collabs")
    public String collabRequests(Model model) {
        model.addAttribute("activePage", "collabs");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("collabs", partnerOpsService.listCollabRequests());
        model.addAttribute("collabTypes", COLLAB_TYPES);
        model.addAttribute("collabStatuses", COLLAB_STATUSES);
        return "admin/collabs";
    }

    @PostMapping("/collabs/create")
    public String createCollab(
            @RequestParam String requesterName,
            @RequestParam String brandOrHandle,
            @RequestParam String email,
            @RequestParam(required = false) String phone,
            @RequestParam(required = false) String city,
            @RequestParam(defaultValue = "BRAND_PARTNERSHIP") String collabType,
            @RequestParam(required = false) String proposedBudgetOrTier,
            @RequestParam String proposalSummary,
            @RequestParam(required = false) String portfolioUrl,
            RedirectAttributes ra) {
        var saved = partnerOpsService.submitCollabRequest(
                requesterName, brandOrHandle, email, phone, city, collabType,
                proposedBudgetOrTier, proposalSummary, portfolioUrl);
        ra.addFlashAttribute("success", "Logged Collab Request " + saved.getRequestCode() + ".");
        return "redirect:/admin/collabs";
    }

    @PostMapping("/collabs/{id}/decide")
    public String decideCollab(
            @PathVariable Long id,
            @RequestParam String status,
            @RequestParam(required = false) String adminDecisionNote,
            Principal principal,
            RedirectAttributes ra) {
        var saved = partnerOpsService.decideCollabRequest(
                id, status, adminDecisionNote, principal != null ? principal.getName() : "admin");
        ra.addFlashAttribute("success", "Collab " + saved.getRequestCode() + " updated to " + saved.getStatus() + ".");
        return "redirect:/admin/collabs";
    }

    // ==================== REFUND POLICIES & REFUND REQUESTS ====================

    @GetMapping("/refunds")
    public String refundsAndPolicies(Model model) {
        model.addAttribute("activePage", "refunds");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("policies", partnerOpsService.listAllRefundPolicies());
        model.addAttribute("refundRequests", partnerOpsService.listRefundRequests());
        model.addAttribute("policyScopes", POLICY_SCOPES);
        model.addAttribute("refundModes", REFUND_MODES);
        model.addAttribute("refundStatuses", REFUND_STATUSES);
        return "admin/refunds";
    }

    @PostMapping("/refunds/policies/save")
    public String saveRefundPolicy(
            @RequestParam(required = false) Long id,
            @RequestParam String policyCode,
            @RequestParam String title,
            @RequestParam(defaultValue = "ALL") String categoryScope,
            @RequestParam(defaultValue = "7") int returnWindowDays,
            @RequestParam(defaultValue = "14") int exchangeWindowDays,
            @RequestParam(defaultValue = "ORIGINAL_PAYMENT") String refundMode,
            @RequestParam(defaultValue = "0") int restockingFeePercent,
            @RequestParam(defaultValue = "false") boolean requiresUnwornTags,
            @RequestParam(defaultValue = "false") boolean requiresBoxIntact,
            @RequestParam(defaultValue = "0") int autoApproveUnderRupees,
            @RequestParam String conditionsText,
            @RequestParam(defaultValue = "false") boolean active,
            RedirectAttributes ra) {
        try {
            var saved = partnerOpsService.saveRefundPolicy(
                    id, policyCode, title, categoryScope, returnWindowDays, exchangeWindowDays,
                    refundMode, restockingFeePercent, requiresUnwornTags, requiresBoxIntact,
                    autoApproveUnderRupees, conditionsText, active);
            ra.addFlashAttribute("success", "Saved Refund Policy " + saved.getPolicyCode() + ".");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", "Could not save refund policy: " + ex.getMessage());
        }
        return "redirect:/admin/refunds";
    }

    @PostMapping("/refunds/requests/create")
    public String createRefundRequestFromAdmin(
            @RequestParam String orderCode,
            @RequestParam(defaultValue = "REFUND") String requestType,
            @RequestParam String reason,
            @RequestParam(required = false) String policyCode,
            RedirectAttributes ra) {
        try {
            var saved = partnerOpsService.submitRefundRequest(orderCode, null, requestType, reason, policyCode);
            ra.addFlashAttribute("success", "Created Refund Request " + saved.getRefundCode() + " for order " + saved.getOrderCode() + ".");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/refunds";
    }

    @PostMapping("/refunds/requests/{id}/decide")
    public String decideRefundRequest(
            @PathVariable Long id,
            @RequestParam String status,
            @RequestParam(required = false) Long approvedAmountRupees,
            @RequestParam(required = false) String adminNote,
            Principal principal,
            RedirectAttributes ra) {
        var saved = partnerOpsService.decideRefundRequest(
                id, status, approvedAmountRupees, adminNote, principal != null ? principal.getName() : "admin");
        ra.addFlashAttribute("success", "Refund " + saved.getRefundCode() + " updated to " + saved.getStatus() + " (₹" + saved.getApprovedRupees() + ").");
        return "redirect:/admin/refunds";
    }
}
