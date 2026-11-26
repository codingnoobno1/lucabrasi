package com.lucabrasi.backend.admin;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.service.EnquiryService;
import java.util.List;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/enquiries")
public class AdminEnquiryController {

    private static final List<String> STATUSES = List.of("NEW", "REVIEWING", "CONTACTED", "APPROVED", "CLOSED");

    private final EnquiryService enquiryService;
    private final AppProperties properties;

    public AdminEnquiryController(EnquiryService enquiryService, AppProperties properties) {
        this.enquiryService = enquiryService;
        this.properties = properties;
    }

    @GetMapping
    public String listEnquiries(@RequestParam(defaultValue = "ALL") String type, Model model) {
        model.addAttribute("activePage", "enquiries");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("selectedType", type);
        model.addAttribute("enquiries", enquiryService.listForAdmin(type));
        model.addAttribute("statuses", STATUSES);
        return "admin/enquiries";
    }

    @PostMapping("/{id}/status")
    public String updateEnquiry(
            @PathVariable Long id,
            @RequestParam String status,
            @RequestParam(required = false) String internalNotes,
            RedirectAttributes ra) {
        var saved = enquiryService.updateStatus(id, status, internalNotes);
        ra.addFlashAttribute("success", "Updated enquiry #" + saved.getId() + " (" + saved.getName() + ") → " + saved.getStatus() + ".");
        return "redirect:/admin/enquiries";
    }
}
