package com.lucabrasi.backend.admin;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.service.OrderService;
import com.lucabrasi.backend.service.PartnerOperationsService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Read-oriented workspaces; mutations continue through existing secured handlers. */
@Controller
public class AdminWorkspaceController {
    private final OrderService orders;
    private final PartnerOperationsService partners;
    private final AppProperties properties;

    public AdminWorkspaceController(OrderService orders, PartnerOperationsService partners, AppProperties properties) {
        this.orders = orders;
        this.partners = partners;
        this.properties = properties;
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
        return "admin/coverage";
    }

    @GetMapping("/admin/customers")
    public String customers(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "") String q, Model model) {
        base(model, "customers");
        model.addAttribute("ordersPage", orders.searchOrders(page, q, "ALL", "ALL"));
        model.addAttribute("q", q);
        return "admin/customers";
    }

    @GetMapping("/admin/payments")
    public String payments(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "") String payment, Model model) {
        base(model, "payments");
        model.addAttribute("ordersPage", orders.searchOrders(page, "", "ALL", payment));
        model.addAttribute("payment", payment);
        model.addAttribute("paymentStatuses", java.util.List.of("PENDING", "PAID", "FAILED", "REFUNDED"));
        return "admin/payments";
    }

    @GetMapping("/admin/messages")
    public String messages(Model model) {
        base(model, "messages");
        return "admin/messages";
    }
}
