package com.lucabrasi.backend.admin;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.service.MessageStudioService;
import com.lucabrasi.backend.service.OrderService;
import com.lucabrasi.backend.service.PartnerOperationsService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Read-oriented workspaces; mutations continue through existing secured handlers. */
@Controller
public class AdminWorkspaceController {
    private final OrderService orders;
    private final PartnerOperationsService partners;
    private final AppProperties properties;
    private final MessageStudioService messages;
    private com.lucabrasi.backend.service.OpsMetricsService metrics;
    private com.lucabrasi.backend.service.CustomerDirectoryService customers;
    private com.lucabrasi.backend.service.PinSettingsService pinSettings;

    @org.springframework.beans.factory.annotation.Autowired
    void setCustomers(com.lucabrasi.backend.service.CustomerDirectoryService customers) { this.customers = customers; }

    @org.springframework.beans.factory.annotation.Autowired
    void setPinSettings(com.lucabrasi.backend.service.PinSettingsService pinSettings) { this.pinSettings = pinSettings; }

    @org.springframework.beans.factory.annotation.Autowired
    void setMetrics(com.lucabrasi.backend.service.OpsMetricsService metrics) { this.metrics = metrics; }

    public AdminWorkspaceController(OrderService orders, PartnerOperationsService partners, AppProperties properties,
            MessageStudioService messages) {
        this.orders = orders;
        this.partners = partners;
        this.properties = properties;
        this.messages = messages;
    }

    private void base(Model model, String page) {
        model.addAttribute("activePage", page);
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
    }

    @GetMapping("/admin/dispatch")
    public String dispatch(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "PACKED") String status,
            @RequestParam(required = false) Long orderId, Model model) {
        base(model, "dispatch");
        var result = orders.searchOrders(page, q, status, "ALL");
        model.addAttribute("ordersPage", result);
        model.addAttribute("q", q);
        model.addAttribute("status", status);
        if (orderId != null) {
            var order = orders.getOrder(orderId);
            model.addAttribute("selectedOrder", order);
            var brands = partners.eligibleBrandPartners(order.getPincode());
            var riders = partners.eligibleDeliveryPartners(order.getPincode());
            model.addAttribute("brandPartners", brands);
            model.addAttribute("deliveryPartners", riders);
            model.addAttribute("riderBlocks", partners.cashLimitBlocks(order, riders));
            model.addAttribute("workloads", partners.riderWorkloads());
            model.addAttribute("currentRiderEligible", riders.stream()
                    .anyMatch(p -> p.getId().equals(order.getAssignedDeliveryPartnerId())));
            model.addAttribute("currentBrandEligible", brands.stream()
                    .anyMatch(p -> p.getId().equals(order.getAssignedBrandPartnerId())));
        }
        return "admin/dispatch";
    }

    @GetMapping("/admin/coverage")
    public String coverage(@RequestParam(defaultValue = "") String pin, Model model) {
        base(model, "coverage");
        model.addAttribute("pin", pin);
        model.addAttribute("brandPartners", partners.listApprovedBrandPartners());
        model.addAttribute("deliveryPartners", partners.listActiveDeliveryPartners());
        if (!pin.isBlank()) model.addAttribute("coverage", partners.checkLocationServiceability(pin));
        model.addAttribute("pinDirectory", pinSettings.directory(partners));
        return "admin/coverage";
    }

    @GetMapping("/admin/customers")
    public String customers(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "") String q, Model model) {
        base(model, "customers");
        var rows = customers.search(q, page);
        model.addAttribute("customers", rows.stream().limit(com.lucabrasi.backend.service.CustomerDirectoryService.PAGE).toList());
        model.addAttribute("hasNext", rows.size() > com.lucabrasi.backend.service.CustomerDirectoryService.PAGE);
        model.addAttribute("page", page);
        model.addAttribute("totalCustomers", customers.total());
        model.addAttribute("followUps", customers.followUpsDue());
        model.addAttribute("q", q);
        return "admin/customers";
    }

    @GetMapping("/admin/customers/profile")
    public String customerProfile(@RequestParam String email, Model model, RedirectAttributes ra) {
        base(model, "customers");
        try {
            model.addAttribute("profile", customers.profile(email));
        } catch (IllegalArgumentException ex) {
            ra.addFlashAttribute("error", ex.getMessage());
            return "redirect:/admin/customers";
        }
        return "admin/customer-profile";
    }

    @PostMapping("/admin/customers/notes")
    public String addCustomerNote(@RequestParam String email, @RequestParam(defaultValue = "") String note,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate followUpOn,
            RedirectAttributes ra) {
        try {
            customers.addNote(email, note, followUpOn);
            ra.addFlashAttribute("success", "Note saved.");
        } catch (IllegalArgumentException ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        ra.addAttribute("email", email);
        return "redirect:/admin/customers/profile";
    }

    @PostMapping("/admin/coverage/pin")
    public String setPinPause(@RequestParam String pincode, @RequestParam boolean paused,
            @RequestParam(defaultValue = "") String note, RedirectAttributes ra) {
        try {
            pinSettings.setPaused(pincode, paused, note);
            ra.addFlashAttribute("success", (paused ? "Paused deliveries to " : "Resumed deliveries to ") + pincode.trim() + ".");
        } catch (IllegalArgumentException ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/coverage";
    }

    @GetMapping("/admin/payments")
    public String payments(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "") String payment,
            @RequestParam(defaultValue = "ALL") String view,
            @RequestParam(defaultValue = "") String period,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate from,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate to,
            Model model) {
        base(model, "payments");
        if (from == null && to == null && !"all".equals(period)) {
            from = java.time.LocalDate.now(OrderService.INDIA).minusDays(6);
        }
        model.addAttribute("ordersPage", orders.searchOrders(page,
                new OrderService.OrderFilter("", "EXCEPTIONS".equals(view) ? "EXCEPTIONS" : "ALL", payment, from, to, null, null)));
        model.addAttribute("summary", metrics.paymentSummary(from, to));
        model.addAttribute("from", from);
        model.addAttribute("to", to);
        model.addAttribute("view", view);
        model.addAttribute("settlements", partners.recentSettlements(null));
        model.addAttribute("period", from == null && to == null ? "all" : "");
        model.addAttribute("payment", payment);
        model.addAttribute("paymentStatuses", java.util.List.of("PENDING", "PAID", "FAILED", "REFUNDED"));
        return "admin/payments";
    }

    @GetMapping("/admin/messages")
    public String messages(@RequestParam(defaultValue = "") String orderCode,
            @RequestParam(required = false) Long draft, Model model) {
        base(model, "messages");
        model.addAttribute("drafts", messages.drafts());
        if (draft != null) messages.draft(draft).ifPresent(d -> {
            model.addAttribute("draftSubject", d.subject());
            model.addAttribute("draftBody", d.body());
        });
        model.addAttribute("mailConfigured", messages.isConfigured());
        model.addAttribute("messageLog", messages.recent());
        model.addAttribute("orderCode", orderCode);
        model.addAttribute("hourlyLimit", MessageStudioService.MAX_SENT_PER_HOUR);
        return "admin/messages";
    }

    @PostMapping("/admin/messages/drafts")
    public String saveDraft(@RequestParam(defaultValue = "") String name, @RequestParam(defaultValue = "") String subject,
            @RequestParam(defaultValue = "") String body, java.security.Principal principal, RedirectAttributes ra) {
        try {
            messages.saveDraft(principal.getName(), name, subject, body);
            ra.addFlashAttribute("success", "Draft saved.");
        } catch (IllegalArgumentException ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/messages";
    }

    @PostMapping("/admin/messages/drafts/{id}/delete")
    public String deleteDraft(@org.springframework.web.bind.annotation.PathVariable long id, RedirectAttributes ra) {
        messages.deleteDraft(id);
        ra.addFlashAttribute("success", "Draft deleted.");
        return "redirect:/admin/messages";
    }

    @PostMapping("/admin/messages/test")
    public String sendTest(@RequestParam(defaultValue = "") String subject, @RequestParam(defaultValue = "") String body,
            java.security.Principal principal, RedirectAttributes ra) {
        try {
            var r = messages.sendTest(principal.getName(), subject, body);
            ra.addFlashAttribute(r.sent() ? "success" : "error", r.sent() ? "Test email sent to " + r.recipient() + "."
                    : "Test email to " + r.recipient() + " could not be sent.");
        } catch (IllegalArgumentException | IllegalStateException ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        ra.addFlashAttribute("draftSubject", subject);
        ra.addFlashAttribute("draftBody", body);
        return "redirect:/admin/messages";
    }

    @PostMapping("/admin/messages/send")
    public String sendMessage(@RequestParam(defaultValue = "") String recipient,
            @RequestParam(defaultValue = "") String orderCode,
            @RequestParam(defaultValue = "") String subject,
            @RequestParam(defaultValue = "") String body,
            java.security.Principal principal, RedirectAttributes ra) {
        try {
            var result = messages.send(principal.getName(), recipient, orderCode, subject, body);
            if (result.sent()) ra.addFlashAttribute("success", "Email sent to " + result.recipient() + ".");
            else ra.addFlashAttribute("error", "Email to " + result.recipient() + " could not be sent. Try again later.");
        } catch (IllegalArgumentException | IllegalStateException ex) {
            ra.addFlashAttribute("error", ex.getMessage());
            ra.addFlashAttribute("draftRecipient", recipient);
            ra.addFlashAttribute("draftSubject", subject);
            ra.addFlashAttribute("draftBody", body);
        }
        ra.addAttribute("orderCode", orderCode);
        return "redirect:/admin/messages";
    }
}
