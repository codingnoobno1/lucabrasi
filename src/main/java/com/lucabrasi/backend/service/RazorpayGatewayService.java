package com.lucabrasi.backend.service;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.payments.RazorpaySdkFactory;
import com.razorpay.RazorpayClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONObject;
import org.springframework.stereotype.Service;

@Service
public class RazorpayGatewayService {
    private final AppProperties.Razorpay config;
    private final RazorpaySdkFactory sdkFactory;

    public RazorpayGatewayService(AppProperties properties, RazorpaySdkFactory sdkFactory) {
        this.config = properties.getRazorpay();
        this.sdkFactory = sdkFactory;
    }

    public boolean isConfigured() { return config.isConfigured(); }
    public String keyId() { return config.getKeyId(); }

    public ProviderOrder createOrder(long amountPaise, String receipt, Map<String, String> notes) {
        if (!isConfigured()) throw new IllegalStateException("PAYMENT_NOT_CONFIGURED");
        if (amountPaise <= 0) throw new IllegalArgumentException("Payment amount must be positive.");
        try {
            var order = client().orders.create(new JSONObject(Map.of(
                    "amount", amountPaise, "currency", "INR", "receipt", receipt, "notes", notes)));
            String id = order.get("id");
            Number amount = order.get("amount");
            String currency = order.get("currency");
            if (id == null || !id.matches("order_[A-Za-z0-9]+") || amount == null
                    || amount.longValue() != amountPaise || !"INR".equals(currency)) {
                throw new IllegalStateException("Razorpay returned an invalid order.");
            }
            return new ProviderOrder(id, amount.longValue(), currency);
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to communicate with Razorpay Orders API.", ex);
        }
    }

    public boolean verifyCheckoutSignature(String orderId, String paymentId, String suppliedSignature) {
        if (!isConfigured() || orderId == null || paymentId == null || suppliedSignature == null) return false;
        return constantTimeHexEquals(hmacSha256Hex(orderId + "|" + paymentId, config.getKeySecret()), suppliedSignature);
    }

    public boolean verifyWebhookSignature(String rawPayload, String suppliedSignature) {
        String secret = config.getWebhookSecret();
        if (secret == null || secret.isBlank() || rawPayload == null || suppliedSignature == null) return false;
        return constantTimeHexEquals(hmacSha256Hex(rawPayload, secret), suppliedSignature);
    }

    public boolean isPaymentCaptured(String paymentId, String expectedOrderId, long expectedAmountPaise) {
        if (!isConfigured() || paymentId == null || !paymentId.matches("pay_[A-Za-z0-9]+")) return false;
        try {
            var payment = client().payments.fetch(paymentId);
            Number amount = payment.get("amount");
            return expectedOrderId.equals(payment.get("order_id")) && amount != null
                    && amount.longValue() == expectedAmountPaise
                    && "INR".equals(payment.get("currency")) && "captured".equals(payment.get("status"));
        } catch (Exception ex) {
            return false;
        }
    }

    /** Asks Razorpay for a captured INR payment of exactly this amount on the order. */
    public java.util.Optional<String> findCapturedPayment(String razorpayOrderId, long expectedAmountPaise) {
        if (!isConfigured()) throw new IllegalStateException("Razorpay is not configured on this server.");
        if (razorpayOrderId == null || !razorpayOrderId.matches("order_[A-Za-z0-9]+")) {
            throw new IllegalArgumentException("This order has no Razorpay order reference.");
        }
        try {
            for (var payment : client().orders.fetchPayments(razorpayOrderId)) {
                Number amount = payment.get("amount");
                String id = payment.get("id");
                if ("captured".equals(payment.get("status")) && amount != null && amount.longValue() == expectedAmountPaise
                        && "INR".equals(payment.get("currency")) && razorpayOrderId.equals(payment.get("order_id"))
                        && id != null && id.matches("pay_[A-Za-z0-9]+")) {
                    return java.util.Optional.of(id);
                }
            }
            return java.util.Optional.empty();
        } catch (Exception ex) {
            throw new IllegalStateException("Could not reach Razorpay. Try again later.");
        }
    }

    private RazorpayClient client() throws com.razorpay.RazorpayException {
        return sdkFactory.create(config.getKeyId(), config.getKeySecret());
    }

    public static String hmacSha256Hex(String data, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("HMAC calculation failed.", ex);
        }
    }

    private boolean constantTimeHexEquals(String expected, String supplied) {
        if (!supplied.matches("^[a-fA-F0-9]{64}$")) return false;
        return MessageDigest.isEqual(
                expected.toLowerCase().getBytes(StandardCharsets.UTF_8),
                supplied.toLowerCase().getBytes(StandardCharsets.UTF_8)
        );
    }

    public record ProviderOrder(String orderId, long amountPaise, String currency) { }
}
