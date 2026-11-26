package com.lucabrasi.backend.admin;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.service.OrderService;
import java.util.List;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/orders")
public class AdminOrderController {

    private static final List<String> PAYMENT_STATUSES = List.of("PENDING", "PAID", "FAILED", "REFUNDED");
    private static final List<String> FULFILLMENT_STATUSES = List.of(
            "CONFIRMED", "QUALITY_CHECKED", "PACKED", "SHIPPED", "IN_TRANSIT", "DELIVERED", "CANCELLED"
    );

    private final OrderService orderService;
    private final AppProperties properties;

    public AdminOrderController(OrderService orderService, AppProperties properties) {
        this.orderService = orderService;
        this.properties = properties;
    }

    @GetMapping
    public String listOrders(Model model) {
        model.addAttribute("activePage", "orders");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("orders", orderService.listAllOrders());
        return "admin/orders";
    }

    @GetMapping("/{id}")
    public String orderDetail(@PathVariable Long id, Model model) {
        model.addAttribute("activePage", "orders");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("order", orderService.getOrder(id));
        model.addAttribute("paymentStatuses", PAYMENT_STATUSES);
        model.addAttribute("fulfillmentStatuses", FULFILLMENT_STATUSES);
        return "admin/order-detail";
    }

    @PostMapping("/{id}/update")
    public String updateOrder(
            @PathVariable Long id,
            @RequestParam String paymentStatus,
            @RequestParam String fulfillmentStatus,
            @RequestParam(required = false) String courierName,
            @RequestParam(required = false) String trackingNumber,
            @RequestParam(required = false) String trackingUrl,
            RedirectAttributes ra) {
        var updated = orderService.updateFulfillment(id, paymentStatus, fulfillmentStatus, courierName, trackingNumber, trackingUrl);
        ra.addFlashAttribute("success", "Updated order " + updated.getOrderCode() + " (" + updated.getPaymentStatus() + " / " + updated.getFulfillmentStatus() + ").");
        return "redirect:/admin/orders/" + id;
    }
}
