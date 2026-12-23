package com.lucabrasi.backend.payments;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.domain.PaymentEvent;
import com.lucabrasi.backend.repository.CustomerOrderRepository;
import com.lucabrasi.backend.repository.PaymentEventRepository;
import com.lucabrasi.backend.service.CouponService;
import com.lucabrasi.backend.service.StockService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The short database transaction runs after the network status check, under an order lock. */
@Service
public class PaytmSettlementService {
    private final CustomerOrderRepository orders;
    private final PaymentEventRepository events;
    private final CouponService coupons;
    private final EntityManager entityManager;
    private final ObjectMapper json;
    private final StockService stock;
    private com.lucabrasi.backend.service.OrderEmailService orderEmails;

    @org.springframework.beans.factory.annotation.Autowired
    void setOrderEmails(com.lucabrasi.backend.service.OrderEmailService orderEmails) { this.orderEmails = orderEmails; }

    public PaytmSettlementService(CustomerOrderRepository orders, PaymentEventRepository events,
            CouponService coupons, EntityManager entityManager, ObjectMapper json,
            StockService stock) {
        this.orders = orders;
        this.events = events;
        this.coupons = coupons;
        this.entityManager = entityManager;
        this.json = json;
        this.stock = stock;
    }

    @Transactional
    public StorefrontDtos.VerifyPaymentResponse apply(Long orderId, PaytmGatewayService.VerifiedStatus status) {
        var order = orders.findForPaymentUpdate(orderId).orElseThrow(() -> new IllegalArgumentException("Order not found."));
        entityManager.refresh(order, LockModeType.PESSIMISTIC_WRITE);
        if (!"PAYTM".equals(order.getPaymentProvider()) || !status.orderId().equals(order.getProviderOrderId())
                || status.amountPaise() != order.getTotalPaise() || !"INR".equals(order.getCurrency()))
            throw new IllegalStateException("Order changed during payment verification.");
        if ("REFUNDED".equals(order.getPaymentStatus()))
            return new StorefrontDtos.VerifyPaymentResponse(false, order.getOrderCode(), "REFUNDED", "This order has already been refunded.");
        if ("PAID".equals(order.getPaymentStatus())) {
            if ("PAID".equals(status.paymentStatus()) && !status.transactionId().equals(order.getProviderPaymentId()))
                throw new IllegalStateException("Order already settled with a different payment reference.");
            return new StorefrontDtos.VerifyPaymentResponse(true, order.getOrderCode(), "PAID", "Payment already verified.");
        }
        if ("PAID".equals(status.paymentStatus())) {
            order.setPaymentStatus("PAID");
            order.setProviderPaymentId(status.transactionId());
            coupons.incrementUsage(order.getCouponCode());
        } else if ("FAILED".equals(status.paymentStatus()) && "PENDING".equals(order.getPaymentStatus())) {
            order.setPaymentStatus("FAILED");
        }
        orders.save(order);
        stock.sync(order);
        if (orderEmails != null) orderEmails.onChange(order);
        try {
            String material = status.orderId() + ":" + status.transactionId() + ":" + status.paymentStatus();
            String id = "paytm:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(material.getBytes(StandardCharsets.UTF_8)));
            if (!events.existsByProviderEventId(id)) {
                var event = new PaymentEvent();
                event.setProviderEventId(id);
                event.setEventType("payment." + status.paymentStatus().toLowerCase(java.util.Locale.ROOT));
                event.setPaymentProvider("PAYTM");
                event.setProviderOrderId(status.orderId());
                event.setProviderPaymentId(status.transactionId());
                event.setPayloadJson(json.writeValueAsString(Map.of("provider", "PAYTM", "orderId", status.orderId(),
                        "transactionId", status.transactionId(), "amountPaise", status.amountPaise(), "status", status.paymentStatus())));
                events.save(event);
            }
        } catch (Exception ex) { throw new IllegalStateException("Unable to record verified payment event.", ex); }
        return new StorefrontDtos.VerifyPaymentResponse("PAID".equals(order.getPaymentStatus()), order.getOrderCode(),
                order.getPaymentStatus(), "PAID".equals(order.getPaymentStatus()) ? "Payment verified." : "Payment is not confirmed.");
    }
}
