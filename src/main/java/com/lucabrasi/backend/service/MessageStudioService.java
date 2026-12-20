package com.lucabrasi.backend.service;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.customer.CustomerMailService;
import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.domain.MessageLog;
import com.lucabrasi.backend.repository.BrandPartnerRepository;
import com.lucabrasi.backend.repository.CustomerOrderRepository;
import com.lucabrasi.backend.repository.DeliveryPartnerRepository;
import com.lucabrasi.backend.repository.MessageLogRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Sends one plain-text email at a time to someone already on file: the customer of the named order,
 * or a brand or delivery partner. It cannot email arbitrary addresses.
 */
@Service
public class MessageStudioService {
    public static final int MAX_SENT_PER_HOUR = 8;
    private static final Pattern VARIABLE = Pattern.compile("\\{\\{\\s*([a-z_]+)\\s*}}");

    private final CustomerMailService mail;
    private final CustomerOrderRepository orders;
    private final BrandPartnerRepository brands;
    private final DeliveryPartnerRepository riders;
    private final MessageLogRepository log;
    private final AppProperties properties;

    public MessageStudioService(CustomerMailService mail, CustomerOrderRepository orders,
            BrandPartnerRepository brands, DeliveryPartnerRepository riders, MessageLogRepository log,
            AppProperties properties) {
        this.mail = mail;
        this.orders = orders;
        this.brands = brands;
        this.riders = riders;
        this.log = log;
        this.properties = properties;
    }

    public boolean isConfigured() {
        return mail.isConfigured();
    }

    public List<MessageLog> recent() {
        return log.findTop20ByOrderByCreatedAtDescIdDesc();
    }

    public record Result(String recipient, boolean sent) { }

    public Result send(String actor, String recipient, String orderCode, String subject, String body) {
        if (!mail.isConfigured()) throw new IllegalStateException("Email sending is not set up on this server.");
        String to = recipient == null ? "" : recipient.trim().toLowerCase(Locale.ROOT);
        String code = orderCode == null || orderCode.isBlank() ? null : orderCode.trim().toUpperCase(Locale.ROOT);
        String cleanSubject = subject == null ? "" : subject.strip();
        String cleanBody = body == null ? "" : body.strip();
        if (cleanSubject.isEmpty() || cleanSubject.length() > 200 || cleanSubject.contains("\n") || cleanSubject.contains("\r")) {
            throw new IllegalArgumentException("Enter a one-line subject of up to 200 characters.");
        }
        if (cleanBody.isEmpty() || cleanBody.length() > 5000) {
            throw new IllegalArgumentException("Enter a message of up to 5,000 characters.");
        }

        Map<String, String> values = new HashMap<>();
        CustomerOrder order = null;
        if (code != null) {
            order = orders.findByOrderCodeIgnoreCase(code)
                    .orElseThrow(() -> new IllegalArgumentException("No order found with code " + code + "."));
            if (to.isEmpty()) to = order.getCustomerEmail().trim().toLowerCase(Locale.ROOT);
            values.put("customer_name", order.getCustomerName());
            values.put("order_code", order.getOrderCode());
            values.put("tracking_link", order.getTrackingUrl() != null && !order.getTrackingUrl().isBlank()
                    ? order.getTrackingUrl()
                    : properties.getStorefrontUrl().replaceAll("/+$", "") + "/track-order?orderCode=" + order.getOrderCode());
        }
        if (to.isEmpty()) throw new IllegalArgumentException("Enter a recipient or an order code.");
        final String address = to;
        var brand = brands.findByEmailIgnoreCase(address);
        var rider = riders.findByEmailIgnoreCase(address);
        brand.ifPresent(b -> values.put("partner_name", b.getContactName()));
        rider.ifPresent(r -> values.put("partner_name", r.getFullName()));
        boolean isOrderCustomer = order != null && order.getCustomerEmail().trim().equalsIgnoreCase(address);
        if (!isOrderCustomer && brand.isEmpty() && rider.isEmpty()) {
            throw new IllegalArgumentException(order != null
                    ? "That address is not the customer on order " + order.getOrderCode() + "."
                    : "Recipients must be a partner on file, or the customer of the order code you enter.");
        }

        String finalSubject = fill(cleanSubject, values);
        String finalBody = fill(cleanBody, values);
        if (log.countByStatusAndCreatedAtAfter("SENT", Instant.now().minus(Duration.ofHours(1))) >= MAX_SENT_PER_HOUR) {
            throw new IllegalStateException("Hourly sending limit reached (" + MAX_SENT_PER_HOUR + "). Try again later.");
        }

        boolean sent = mail.sendPlain(address, finalSubject, finalBody);
        MessageLog entry = new MessageLog();
        entry.setRecipient(address);
        entry.setSubject(finalSubject.length() > 200 ? finalSubject.substring(0, 200) : finalSubject);
        entry.setOrderCode(order != null ? order.getOrderCode() : null);
        entry.setStatus(sent ? "SENT" : "FAILED");
        entry.setSentBy(actor);
        log.save(entry);
        return new Result(address, sent);
    }

    /** Replaces {{name}} placeholders; refuses to send any it cannot fill. */
    private static String fill(String text, Map<String, String> values) {
        Matcher m = VARIABLE.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String value = values.get(m.group(1));
            if (value == null) {
                throw new IllegalArgumentException("Cannot fill {{" + m.group(1) + "}}. "
                        + ("partner_name".equals(m.group(1)) ? "Send it to a partner's email." : "Enter an order code."));
            }
            m.appendReplacement(out, Matcher.quoteReplacement(value));
        }
        m.appendTail(out);
        if(out.indexOf("{{")>=0 || out.indexOf("}}")>=0) throw new IllegalArgumentException("Remove or complete all message placeholders.");
        return out.toString();
    }
}
