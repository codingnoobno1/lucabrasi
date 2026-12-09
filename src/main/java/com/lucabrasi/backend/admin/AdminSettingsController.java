package com.lucabrasi.backend.admin;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.domain.StoreSettings;
import com.lucabrasi.backend.service.MediaStorageService;
import com.lucabrasi.backend.service.StoreSettingsService;
import java.util.List;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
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
    private final MediaStorageService mediaStorageService;
    private final AppProperties properties;

    public AdminSettingsController(
            StoreSettingsService settingsService,
            MediaStorageService mediaStorageService,
            AppProperties properties) {
        this.settingsService = settingsService;
        this.mediaStorageService = mediaStorageService;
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
        model.addAttribute("paytmConfigured", properties.getPaytm().isConfigured());
        model.addAttribute("paytmEnvironment", properties.getPaytm().getEnvironment().name());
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
            @RequestParam(required = false) String instagramUrl,
            @RequestParam(required = false) String facebookUrl,
            @RequestParam(required = false) String linkedinUrl,
            @RequestParam(required = false) String ownerName,
            @RequestParam(required = false) String ownerTitle,
            @RequestParam(required = false) String ownerDescription,
            @RequestParam(required = false) String ownerPhotoUrl,
            @RequestParam(value = "ownerPhotoFile", required = false) MultipartFile ownerPhotoFile,
            @RequestParam(defaultValue = "false") boolean removeOwnerPhoto,
            RedirectAttributes ra) {
        try {
            StoreSettings existing = settingsService.get();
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
            s.setInstagramUrl(cleanSocialUrl(instagramUrl));
            s.setFacebookUrl(cleanSocialUrl(facebookUrl));
            s.setLinkedinUrl(cleanSocialUrl(linkedinUrl));
            s.setOwnerName(ownerName != null ? ownerName.trim() : "");
            s.setOwnerTitle(ownerTitle != null ? ownerTitle.trim() : "");
            s.setOwnerDescription(ownerDescription != null ? ownerDescription.trim() : "");

            if (ownerPhotoFile != null && !ownerPhotoFile.isEmpty()) {
                MediaStorageService.StoredMedia stored = mediaStorageService.store(ownerPhotoFile, "brand");
                if (!"IMAGE".equalsIgnoreCase(stored.mediaType())) {
                    throw new IllegalArgumentException("Owner profile photo must be an image (JPG, PNG, WebP, or AVIF).");
                }
                s.setOwnerPhotoUrl(stored.deliveryUrl());
            } else if (removeOwnerPhoto) {
                s.setOwnerPhotoUrl("");
            } else if (ownerPhotoUrl != null) {
                s.setOwnerPhotoUrl(ownerPhotoUrl.trim());
            } else {
                s.setOwnerPhotoUrl(existing.getOwnerPhotoUrl() != null ? existing.getOwnerPhotoUrl() : "");
            }

            settingsService.update(s);
            ra.addFlashAttribute("success", "Saved store settings, social links, and owner profile.");
        } catch (Exception ex) {
            ra.addFlashAttribute("error", "Could not save store settings: " + ex.getMessage());
        }
        return "redirect:/admin/settings";
    }

    private String cleanSocialUrl(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return "";
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return "https://" + trimmed;
        }
        return trimmed;
    }
}
