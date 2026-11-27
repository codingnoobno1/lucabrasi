package com.lucabrasi.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.payments.RustIntentResult;
import com.lucabrasi.backend.payments.RustPaymentGatewayClient;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

@Service
public class RazorpayGatewayService {

    private final AppProperties.Razorpay config;
    private final ObjectMapper objectMapper;
    private final RustPaymentGatewayClient rustClient;
    private final HttpClient httpClient;

    public RazorpayGatewayService(
            AppProperties properties,
            ObjectMapper objectMapper,
            RustPaymentGatewayClient rustClient) {
        this.config = properties.getRazorpay();
        this.objectMapper = objectMapper;
        this.rustClient = rustClient;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public boolean isConfigured() {
        return config.isConfigured();
    }

    public String keyId() {
        return config.getKeyId();
    }

    public ProviderOrder createOrder(long amountPaise, String receipt, Map<String, String> notes) {
        if (rustClient.isRustMode()) {
            RustIntentResult res = rustClient.createIntent(receipt, amountPaise, "razorpay");
            if (!res.getConfigured() || res.getProviderOrderId() == null) {
                throw new IllegalStateException("PAYMENT_NOT_CONFIGURED");
            }
            return new ProviderOrder(res.getProviderOrderId(), res.getAmountPaise(), res.getCurrency());
        }
        if (!config.isConfigured()) {
            throw new IllegalStateException("PAYMENT_NOT_CONFIGURED");
        }
        try {
            String body = objectMapper.writeValueAsString(Map.of(
                    "amount", amountPaise,
                    "currency", "INR",
                    "receipt", receipt,
                    "notes", notes
            ));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.razorpay.com/v1/orders"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", basicAuth())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Razorpay order creation failed with HTTP " + response.statusCode());
            }
            JsonNode json = objectMapper.readTree(response.body());
            return new ProviderOrder(
                    json.path("id").asText(),
                    json.path("amount").asLong(),
                    json.path("currency").asText("INR")
            );
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to communicate with Razorpay Orders API.", ex);
        }
    }

    public boolean verifyCheckoutSignature(String orderId, String paymentId, String suppliedSignature) {
        if (orderId == null || paymentId == null || suppliedSignature == null) {
            return false;
        }
        if (rustClient.isRustMode()) {
            return rustClient.verifyCheckoutSignature(orderId, paymentId, suppliedSignature);
        }
        if (!config.isConfigured()) {
            return false;
        }
        String expected = hmacSha256Hex(orderId + "|" + paymentId, config.getKeySecret());
        return constantTimeHexEquals(expected, suppliedSignature);
    }

    public boolean verifyWebhookSignature(String rawPayload, String suppliedSignature) {
        if (rawPayload == null || suppliedSignature == null) {
            return false;
        }
        if (rustClient.isRustMode()) {
            return rustClient.verifyRazorpayWebhook(rawPayload, suppliedSignature);
        }
        String secret = config.getWebhookSecret();
        if (secret == null || secret.isBlank()) {
            return false;
        }
        String expected = hmacSha256Hex(rawPayload, secret);
        return constantTimeHexEquals(expected, suppliedSignature);
    }

    public boolean isPaymentCaptured(String paymentId, String expectedOrderId, long expectedAmountPaise) {
        if (!config.isConfigured()) return false;
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.razorpay.com/v1/payments/" + paymentId))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", basicAuth())
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return false;
            }
            JsonNode json = objectMapper.readTree(response.body());
            return expectedOrderId.equals(json.path("order_id").asText())
                    && expectedAmountPaise == json.path("amount").asLong()
                    && "INR".equalsIgnoreCase(json.path("currency").asText())
                    && "captured".equalsIgnoreCase(json.path("status").asText());
        } catch (Exception ex) {
            return false;
        }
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

    private String basicAuth() {
        String raw = config.getKeyId() + ":" + config.getKeySecret();
        return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public record ProviderOrder(String orderId, long amountPaise, String currency) {}
}
