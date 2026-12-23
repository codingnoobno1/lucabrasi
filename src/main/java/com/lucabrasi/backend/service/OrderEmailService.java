package com.lucabrasi.backend.service;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.customer.CustomerMailService;
import com.lucabrasi.backend.domain.CustomerOrder;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Automatic customer emails when an order is paid, goes out for delivery (with the delivery code) and is
 * delivered. Off unless ORDER_EMAILS_ENABLED=true, because the shared mail budget is small. Each email is
 * sent once, after the order change is saved, on a background thread so the order is never held up by SMTP.
 */
@Service
public class OrderEmailService {
    public static final String PAID = "PAID";
    public static final String OUT_FOR_DELIVERY = "OUT_FOR_DELIVERY";
    public static final String DELIVERED = "DELIVERED";

    private final JdbcTemplate jdbc;
    private final CustomerMailService mail;
    private final AppProperties properties;
    private final boolean enabled;
    private final ExecutorService sender = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "order-email");
        t.setDaemon(true);
        return t;
    });

    public OrderEmailService(JdbcTemplate jdbc, CustomerMailService mail, AppProperties properties,
            @Value("${app.notifications.order-emails:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.mail = mail;
        this.properties = properties;
        this.enabled = enabled;
    }

    public boolean isEnabled() { return enabled; }

    /** Call after changing an order's payment or delivery state; works out which email, if any, is due. */
    public void onChange(CustomerOrder order) {
        if (!enabled || order == null || order.getId() == null) return;
        String event = "DELIVERED".equals(order.getDeliveryStatus()) || "DELIVERED".equals(order.getFulfillmentStatus()) ? DELIVERED
                : "OUT_FOR_DELIVERY".equals(order.getDeliveryStatus()) ? OUT_FOR_DELIVERY
                : "PAID".equals(order.getPaymentStatus()) && !List.of("CANCELLED").contains(order.getFulfillmentStatus()) ? PAID
                : null;
        if (event == null) return;
        try {
            jdbc.update("INSERT INTO order_emails(order_id,event) VALUES(?,?)", order.getId(), event);
        } catch (DuplicateKeyException already) {
            return;
        }
        String to = order.getCustomerEmail();
        String subject = subject(event, order);
        String body = body(event, order);
        long id = order.getId();
        Runnable send = () -> {
            boolean ok = mail.sendPlain(to, subject, body);
            jdbc.update("UPDATE order_emails SET status=? WHERE order_id=? AND event=?", ok ? "SENT" : "FAILED", id, event);
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { sender.submit(send); }
            });
        } else {
            sender.submit(send);
        }
    }

    private String tracking(CustomerOrder o) {
        return o.getTrackingUrl() != null && !o.getTrackingUrl().isBlank() ? o.getTrackingUrl()
                : properties.getStorefrontUrl().replaceAll("/+$", "") + "/track-order?orderCode=" + o.getOrderCode();
    }

    private static String subject(String event, CustomerOrder o) {
        return switch (event) {
            case PAID -> "Order " + o.getOrderCode() + " confirmed";
            case OUT_FOR_DELIVERY -> "Order " + o.getOrderCode() + " is out for delivery";
            default -> "Order " + o.getOrderCode() + " delivered";
        };
    }

    private String body(String event, CustomerOrder o) {
        String hello = "Hello " + o.getCustomerName() + ",\n\n";
        String sign = "\n\nLuca Brasi International";
        return switch (event) {
            case PAID -> hello + "Thank you. We have received your payment of Rs " + o.getTotalRupees() + " for order "
                    + o.getOrderCode() + ". We will email you when it is on its way.\nTrack it here: " + tracking(o) + sign;
            case OUT_FOR_DELIVERY -> hello + "Your order " + o.getOrderCode() + " is out for delivery today."
                    + (o.getDeliveryOtp() != null ? "\nYour delivery code is " + o.getDeliveryOtp()
                        + ". Give it to the delivery partner only after you receive your parcel." : "")
                    + (List.of("PENDING", "FAILED").contains(o.getPaymentStatus()) ? "\nPlease keep Rs " + o.getTotalRupees() + " ready to pay." : "")
                    + "\nTrack it here: " + tracking(o) + sign;
            default -> hello + "Your order " + o.getOrderCode() + " has been delivered. We hope you enjoy it."
                    + "\nIf anything is wrong, reply to this email within 7 days." + sign;
        };
    }
}
