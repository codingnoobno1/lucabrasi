package com.lucabrasi.backend.admin;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.domain.StoreSettings;
import com.lucabrasi.backend.service.StoreSettingsService;
import java.util.List;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/settings")
public class AdminSettingsController {

    private static final List<String> THEMES = List.of(
            "royal-blue-prestige",
            "noir-champagne",
            "royal-heritage",
            "executive-ivory",
            "noir-atelier",
            "emerald-estate",
            "burgundy-reserve",
            "arctic-minimal",
            "marketplace-mosaic"
    );

    private final StoreSettingsService settingsService;
    private final AppProperties properties;

    public AdminSettingsController(StoreSettingsService settingsService, AppProperties properties) {
        this.settingsService = settingsService;
        this.properties = properties;
    }

    @GetMapping
    public String settingsPage(Model model) {
        model.addAttribute("activePage", "settings");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("settings", settingsService.get());
        model.addAttribute("themes", THEMES);
        model.addAttribute("mediaProvider", properties.getMedia().getProvider());
        model.addAttribute("mediaStorageDir", properties.getMedia().getStorageDir());
        model.addAttribute("azureStorageAccount", properties.getMedia().getAzure().getAccountName());
        model.addAttribute("azureImagesContainer", properties.getMedia().getAzure().getContainerImages());
        model.addAttribute("azureVideosContainer", properties.getMedia().getAzure().getContainerVideos());
        model.addAttribute("adminTotpEnabled", properties.getAdmin().getTotpSecret() != null && !properties.getAdmin().getTotpSecret().isBlank());
        model.addAttribute("razorpayConfigured", properties.getRazorpay().isConfigured());
        return "admin/settings";
    }

    @PostMapping
    public String saveSettings(
            @RequestParam String brandName,
            @RequestParam String address,
            @RequestParam String email,
            @RequestParam(required = false) String whatsappNumber,
            @RequestParam(required = false) String supportPhone,
            @RequestParam(required = false) String supportHours,
            @RequestParam String activeThemeId,
            @RequestParam int freeDeliveryThreshold,
            @RequestParam int flatDeliveryFee,
            @RequestParam String defaultOfferTitle,
            RedirectAttributes ra) {
        StoreSettings s = new StoreSettings();
        s.setBrandName(brandName.trim());
        s.setAddress(address.trim());
        s.setEmail(email.trim());
        s.setWhatsappNumber(whatsappNumber != null ? whatsappNumber.trim() : "");
        s.setSupportPhone(supportPhone != null ? supportPhone.trim() : "");
        s.setSupportHours(supportHours != null ? supportHours.trim() : "");
        s.setActiveThemeId(activeThemeId.trim());
        s.setFreeDeliveryThreshold(freeDeliveryThreshold);
        s.setFlatDeliveryFee(flatDeliveryFee);
        s.setDefaultOfferTitle(defaultOfferTitle.trim());
        settingsService.update(s);
        ra.addFlashAttribute("success", "Saved Luca Brasi store settings to PostgreSQL.");
        return "redirect:/admin/settings";
    }
}
