package com.lucabrasi.backend.admin;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.service.CatalogService;
import com.lucabrasi.backend.service.PricingService;
import java.security.Principal;
import java.util.List;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/pricing")
public class AdminPricingController {

    private static final List<String> OFFER_PRESETS = List.of(
            "Startup Offer",
            "Launch Offer",
            "Limited Period Offer",
            "Founder's Edit",
            "Festive Privilege",
            "Daily Deal"
    );

    private final CatalogService catalogService;
    private final PricingService pricingService;
    private final AppProperties properties;

    public AdminPricingController(CatalogService catalogService, PricingService pricingService, AppProperties properties) {
        this.catalogService = catalogService;
        this.pricingService = pricingService;
        this.properties = properties;
    }

    @GetMapping
    public String pricingPage(Model model) {
        model.addAttribute("activePage", "pricing");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("products", catalogService.listAllProductsForAdmin());
        model.addAttribute("categories", catalogService.listCategories(false));
        model.addAttribute("offerPresets", OFFER_PRESETS);
        model.addAttribute("auditLogs", pricingService.recentAuditLogs());
        return "admin/pricing";
    }

    @PostMapping("/{productId}")
    public String updateProductPrice(
            @PathVariable Long productId,
            @RequestParam int mrp,
            @RequestParam int price,
            @RequestParam String offerTitle,
            @RequestParam(required = false) String reason,
            Principal principal,
            RedirectAttributes ra) {
        try {
            String actor = principal != null ? principal.getName() : "admin";
            var updated = pricingService.updateProductPricing(productId, mrp, price, offerTitle, actor, reason);
            ra.addFlashAttribute("success", "Updated pricing for " + updated.getName() + " → ₹" + updated.getPrice() + " (" + updated.getDiscountPercent() + "% off).");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/pricing";
    }

    @PostMapping("/bulk-discount")
    public String bulkDiscount(
            @RequestParam(required = false) Long categoryId,
            @RequestParam int discountPercent,
            @RequestParam String offerTitle,
            Principal principal,
            RedirectAttributes ra) {
        try {
            String actor = principal != null ? principal.getName() : "admin";
            int count = pricingService.applyDailyBulkDiscount(categoryId, discountPercent, offerTitle, actor);
            ra.addFlashAttribute("success", "Applied " + discountPercent + "% " + offerTitle + " across " + count + " product(s) with audit entries recorded.");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/pricing";
    }
}
