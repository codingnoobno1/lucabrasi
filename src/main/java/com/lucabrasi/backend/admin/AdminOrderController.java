package com.lucabrasi.backend.admin;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.customer.CustomerMailService;
import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.service.OrderService;
import com.lucabrasi.backend.service.PartnerOperationsService;
import java.security.Principal;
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
    private final PartnerOperationsService partnerOpsService;
    private final AppProperties properties;
    private final CustomerMailService mail;

    public AdminOrderController(
            OrderService orderService,
            PartnerOperationsService partnerOpsService,
            AppProperties properties,
            CustomerMailService mail) {
        this.orderService = orderService;
        this.partnerOpsService = partnerOpsService;
        this.properties = properties;
        this.mail = mail;
    }

    @GetMapping
    public String listOrders(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(defaultValue = "ALL") String payment, Model model) {
        model.addAttribute("activePage", "orders");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        var ordersPage = orderService.searchOrders(page, q, status, payment);
        model.addAttribute("q", q);
        model.addAttribute("status", status);
        model.addAttribute("payment", payment);
        model.addAttribute("paymentStatuses", PAYMENT_STATUSES);
        model.addAttribute("ordersPage", ordersPage);
        model.addAttribute("orders", ordersPage.getContent());
        return "admin/orders";
    }

    @PostMapping("/{id}/stock/retry")
    public String retryStock(@PathVariable Long id,RedirectAttributes ra) {
        try {
            var order=orderService.retryStock(id);
            ra.addFlashAttribute(order.hasStockShortage()?"error":"success",order.hasStockShortage()?"Stock is still insufficient. Check inventory before dispatch.":"Stock allocated successfully.");
        } catch(IllegalArgumentException ex) {ra.addFlashAttribute("error",ex.getMessage());}
        return "redirect:/admin/orders/"+id;
    }

    @GetMapping("/{id}")
    public String orderDetail(@PathVariable Long id, Model model) {
        model.addAttribute("activePage", "orders");
        model.addAttribute("storefrontUrl", properties.getStorefrontUrl());
        model.addAttribute("order", orderService.getOrder(id));
        model.addAttribute("paymentStatuses", PAYMENT_STATUSES);
        model.addAttribute("fulfillmentStatuses", FULFILLMENT_STATUSES);
        model.addAttribute("brandPartners", partnerOpsService.listApprovedBrandPartners());
        model.addAttribute("deliveryPartners", partnerOpsService.listActiveDeliveryPartners());
        model.addAttribute("activePolicies", partnerOpsService.listActiveRefundPolicies());
        return "admin/order-detail";
    }

    @PostMapping("/{id}/accept")
    public String acceptOrder(@PathVariable Long id, Principal principal, RedirectAttributes ra) {
        var updated = partnerOpsService.acceptOrder(id, principal != null ? principal.getName() : "admin");
        ra.addFlashAttribute("success", "Order " + updated.getOrderCode() + " ACCEPTED for fulfillment.");
        return "redirect:/admin/orders/" + id;
    }

    @PostMapping("/{id}/reject")
    public String rejectOrder(
            @PathVariable Long id,
            @RequestParam(required = false) String reason,
            Principal principal,
            RedirectAttributes ra) {
        var updated = partnerOpsService.rejectOrder(id, principal != null ? principal.getName() : "admin", reason);
        ra.addFlashAttribute("success", "Order " + updated.getOrderCode() + " REJECTED (" + updated.getRejectionReason() + ").");
        return "redirect:/admin/orders/" + id;
    }

    @PostMapping("/{id}/assign")
    public String assignPartners(
            @PathVariable Long id,
            @RequestParam(required = false) Long brandPartnerId,
            @RequestParam(required = false) Long deliveryPartnerId,
            Principal principal,
            RedirectAttributes ra) {
        try {
            String previousCode = orderService.getOrder(id).getDeliveryOtp();
            var updated = partnerOpsService.assignPartnersToOrder(
                    id, brandPartnerId, deliveryPartnerId, principal != null ? principal.getName() : "admin");
            String otpMsg = updated.getDeliveryOtp() != null && !updated.getDeliveryOtp().equals(previousCode)
                    ? emailDeliveryCode(updated) : "";
            ra.addFlashAttribute("success", "Assigned partners to order " + updated.getOrderCode() + otpMsg);
        } catch (Exception ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/orders/" + id;
    }

    @PostMapping("/{id}/delivery-code")
    public String reissueDeliveryCode(@PathVariable Long id, RedirectAttributes ra) {
        try {
            var updated = partnerOpsService.reissueDeliveryCode(id);
            ra.addFlashAttribute("success", "New delivery code for " + updated.getOrderCode() + emailDeliveryCode(updated));
        } catch (IllegalArgumentException ex) {
            ra.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/orders/" + id;
    }

    /** Sent after the order is saved, so a mail failure never undoes the assignment. */
    private String emailDeliveryCode(CustomerOrder order) {
        return mail.sendDeliveryCode(order.getCustomerEmail(), order.getOrderCode(), order.getDeliveryOtp())
                ? " · Delivery code emailed to the customer"
                : " · Code not emailed. Give the customer this code: " + order.getDeliveryOtp();
    }

    @PostMapping("/{id}/update")
    public String updateOrder(
            @PathVariable Long id,
            @RequestParam String fulfillmentStatus,
            @RequestParam(required = false) String courierName,
            @RequestParam(required = false) String trackingNumber,
            @RequestParam(required = false) String trackingUrl,
            RedirectAttributes ra) {
        var updated = orderService.updateFulfillment(id, null, fulfillmentStatus, courierName, trackingNumber, trackingUrl);
        ra.addFlashAttribute("success", "Updated order " + updated.getOrderCode() + " (" + updated.getPaymentStatus() + " / " + updated.getFulfillmentStatus() + ").");
        return "redirect:/admin/orders/" + id;
    }
}
