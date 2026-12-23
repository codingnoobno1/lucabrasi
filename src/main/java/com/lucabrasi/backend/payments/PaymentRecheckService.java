package com.lucabrasi.backend.payments;

import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.domain.PaymentEvent;
import com.lucabrasi.backend.repository.CustomerOrderRepository;
import com.lucabrasi.backend.repository.PaymentEventRepository;
import com.lucabrasi.backend.service.ActivityService;
import com.lucabrasi.backend.service.OrderService;
import com.lucabrasi.backend.service.RazorpayGatewayService;
import java.util.List;
import org.springframework.stereotype.Service;

/** Lets staff ask the payment provider for an order's real status, for example after a missed webhook. */
@Service
public class PaymentRecheckService {
    private final CustomerOrderRepository orders;
    private final PaymentEventRepository events;
    private final OrderService orderService;
    private final RazorpayGatewayService razorpay;
    private final PaytmGatewayService paytm;
    private final PaytmSettlementService paytmSettlement;
    private final ActivityService activity;

    public PaymentRecheckService(CustomerOrderRepository orders, PaymentEventRepository events, OrderService orderService,
            RazorpayGatewayService razorpay, PaytmGatewayService paytm, PaytmSettlementService paytmSettlement,
            ActivityService activity) {
        this.orders = orders;
        this.events = events;
        this.orderService = orderService;
        this.razorpay = razorpay;
        this.paytm = paytm;
        this.paytmSettlement = paytmSettlement;
        this.activity = activity;
    }

    public List<PaymentEvent> history(CustomerOrder order) {
        String ref = order.getProviderOrderId() != null ? order.getProviderOrderId() : order.getRazorpayOrderId();
        return ref == null ? List.of() : events.findByProviderOrderIdOrderByProcessedAtAscIdAsc(ref);
    }

    /** Returns a message for staff. Network calls happen outside any database lock. */
    public String recheck(Long orderId) {
        CustomerOrder order = orders.findById(orderId).orElseThrow(() -> new IllegalArgumentException("Order not found."));
        if ("PAID".equals(order.getPaymentStatus()) || "REFUNDED".equals(order.getPaymentStatus())) {
            return "Order " + order.getOrderCode() + " is already " + order.getPaymentStatus() + ". Nothing to recheck.";
        }
        String message;
        if ("PAYTM".equals(order.getPaymentProvider())) {
            if (order.getProviderOrderId() == null) throw new IllegalArgumentException("This order has no Paytm reference.");
            var result = paytmSettlement.apply(order.getId(), paytm.fetchStatus(order.getProviderOrderId(), order.getTotalPaise()));
            message = "Paytm reports " + result.paymentStatus() + " for " + order.getOrderCode() + ".";
        } else {
            var captured = razorpay.findCapturedPayment(order.getRazorpayOrderId(), order.getTotalPaise());
            if (captured.isEmpty()) {
                message = "Razorpay shows no captured payment of ₹" + order.getTotalRupees() + " for " + order.getOrderCode() + " yet.";
            } else {
                orderService.settleRazorpayCapture(order.getRazorpayOrderId(), captured.get(), order.getTotalPaise());
                recordEvent(order, captured.get());
                message = "Razorpay confirms payment " + captured.get() + ". " + order.getOrderCode() + " is now PAID.";
            }
        }
        activity.record(ActivityService.ORDER, order.getOrderCode(), "Payment rechecked", message);
        return message;
    }

    private void recordEvent(CustomerOrder order, String paymentId) {
        String eventId = "recheck:" + paymentId;
        if (events.existsByProviderEventId(eventId)) return;
        PaymentEvent event = new PaymentEvent();
        event.setProviderEventId(eventId);
        event.setEventType("payment.captured (staff recheck)");
        event.setPaymentProvider("RAZORPAY");
        event.setRazorpayOrderId(order.getRazorpayOrderId());
        event.setRazorpayPaymentId(paymentId);
        event.setProviderOrderId(order.getRazorpayOrderId());
        event.setProviderPaymentId(paymentId);
        event.setPayloadJson("{\"source\":\"staff_recheck\"}");
        events.save(event);
    }
}
