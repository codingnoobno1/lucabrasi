package com.lucabrasi.backend.admin;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.service.CouponService;
import java.security.Principal;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/coupons")
public class AdminCouponController {

    private final CouponService couponService;
    private final AppProperties properties;

    public AdminCouponController(CouponService couponService, AppProperties properties) {
        this.couponService = couponService;
        this.properties = properties;
    }

    @GetMapping
    public String couponsPage(Model model) {
        var coupons = couponService.listAll();
        long activeCount = coupons.stream().filter(c -> Boolean.TRUE.equals(c.getActive())).count();
        model.addAttribute("activePage", "coupons");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("coupons", coupons);
        model.addAttribute("activeCount", activeCount);
        return "admin/coupons";
    }

    @PostMapping("/{id}")
    public String updateCoupon(
            @PathVariable Long id,
            @RequestParam String dealerName,
            @RequestParam(required = false) String dealerPhone,
            @RequestParam int discountPercent,
            @RequestParam(defaultValue = "0") int minOrderAmount,
            @RequestParam(required = false) Integer maxUses,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate validFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate validUntil,
            @RequestParam(defaultValue = "false") boolean active,
            Principal principal,
            RedirectAttributes ra) {
        try {
            String actor = principal != null ? principal.getName() : "admin";
            var saved = couponService.updateCoupon(id, dealerName, dealerPhone, discountPercent, minOrderAmount, maxUses, validFrom, validUntil, active, actor);
            ra.addFlashAttribute("success", "Saved dealer coupon " + saved.getCode() + " (" + (Boolean.TRUE.equals(saved.getActive()) ? "ACTIVE" : "INACTIVE") + ").");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/coupons";
    }

    @PostMapping("/create")
    public String createCoupon(
            @RequestParam String code,
            @RequestParam String dealerName,
            @RequestParam(defaultValue = "10") int discountPercent,
            @RequestParam(defaultValue = "0") int minOrderAmount,
            @RequestParam(defaultValue = "false") boolean active,
            Principal principal,
            RedirectAttributes ra) {
        try {
            String actor = principal != null ? principal.getName() : "admin";
            var created = couponService.createCoupon(code, dealerName, discountPercent, minOrderAmount, active, actor);
            ra.addFlashAttribute("success", "Created new dealer coupon " + created.getCode() + ".");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/coupons";
    }
}
