package com.lucabrasi.backend.store;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.repository.BrandPartnerRepository;
import com.lucabrasi.backend.service.CatalogService;
import java.security.Principal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/stores")
public class AdminStoreController {

    private final StoreCatalogService stores;
    private final BrandPartnerRepository partners;
    private final CatalogService catalog;
    private final AppProperties properties;

    public AdminStoreController(
        StoreCatalogService stores,
        BrandPartnerRepository partners,
        CatalogService catalog,
        AppProperties properties
    ) {
        this.stores = stores;
        this.partners = partners;
        this.catalog = catalog;
        this.properties = properties;
    }

    @GetMapping
    public String page(@RequestParam(required = false) Long edit, Model model) {
        model.addAttribute("activePage", "stores");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("stores", stores.adminStores());
        model.addAttribute("partners", partners.findAll());
        Store editing = edit == null ? new Store() : stores.adminStore(edit);
        model.addAttribute("editStore", editing);
        model.addAttribute(
            "listings",
            edit == null ? java.util.List.of() : stores.adminListings(edit)
        );
        model.addAttribute(
            "products",
            edit == null
                ? java.util.List.of()
                : catalog
                      .listAllProductsForAdmin()
                      .stream()
                      .filter(p -> StoreCatalogService.allowed(editing, p))
                      .toList()
        );
        return "admin/stores";
    }

    @PostMapping("/save")
    public String save(
        @RequestParam(required = false) Long id,
        @RequestParam(required = false) Long partnerId,
        @RequestParam String name,
        @RequestParam String slug,
        @RequestParam(defaultValue = "") String description,
        @RequestParam String status,
        @RequestParam String dealType,
        @RequestParam int commissionPercent,
        @RequestParam(defaultValue = "") String deliveryPincodes,
        Principal principal,
        RedirectAttributes flash
    ) {
        try {
            var s = stores.save(
                id,
                partnerId,
                name,
                slug,
                description,
                status,
                dealType,
                commissionPercent,
                deliveryPincodes,
                principal.getName()
            );
            flash.addFlashAttribute(
                "success",
                "Store saved. Deal version " + s.dealVersion + "."
            );
            return "redirect:/admin/stores?edit=" + s.id;
        } catch (IllegalArgumentException ex) {
            flash.addFlashAttribute("error", ex.getMessage());
            return "redirect:/admin/stores";
        }
    }

    @PostMapping("/{id}/listings")
    public String listing(
        @PathVariable Long id,
        @RequestParam Long productId,
        @RequestParam(defaultValue = "true") boolean active,
        RedirectAttributes flash
    ) {
        try {
            stores.publish(id, productId, active);
            flash.addFlashAttribute(
                "success",
                active ? "Product added to this store." : "Listing withdrawn."
            );
        } catch (IllegalArgumentException ex) {
            flash.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/stores?edit=" + id;
    }
}
