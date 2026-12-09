package com.lucabrasi.backend.payments;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucabrasi.backend.config.AppProperties;
import com.paytm.pg.merchant.PaytmChecksum;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Official Paytm checksum SDK with signed HTTPS transaction APIs. No card data is handled here. */
@Service
public class PaytmGatewayService {
    private final AppProperties properties;
    private final ObjectMapper json;
    private final HttpClient http;

    @Autowired
    public PaytmGatewayService(AppProperties properties, ObjectMapper json) {
        this(properties, json, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
    }
    PaytmGatewayService(AppProperties properties, ObjectMapper json, HttpClient http) {
        this.properties = properties;
        this.json = json;
        this.http = http;
    }

    public boolean isConfigured() { return properties.getPaytm().isConfigured(); }
    public String environment() { return properties.getPaytm().getEnvironment().name(); }

    public PaymentDtos.PaytmCheckout createTransaction(String orderId, long amountPaise) {
        requireConfigured();
        if (orderId == null || !orderId.matches("[A-Za-z0-9_-]{1,50}") || amountPaise <= 0)
            throw new IllegalArgumentException("Invalid payment order or amount.");
        var config = properties.getPaytm();
        String callback = properties.getPublicBaseUrl().replaceAll("/+$", "") + "/api/v1/payments/paytm/callback";
        if (config.getEnvironment() == AppProperties.Paytm.Environment.PRODUCTION
                && !callback.startsWith("https://")) throw new IllegalStateException("Paytm production requires an HTTPS callback URL.");
        String amount = BigDecimal.valueOf(amountPaise, 2).toPlainString();
        var request = json.valueToTree(Map.of("requestType", "Payment", "mid", config.getMerchantId(),
                "websiteName", config.resolvedWebsiteName(), "orderId", orderId, "callbackUrl", callback,
                "txnAmount", Map.of("value", amount, "currency", "INR"), "userInfo", Map.of("custId", orderId)));
        JsonNode body = postSigned(config.checkoutBaseUrl() + "/theia/api/v1/initiateTransaction?mid="
                + encode(config.getMerchantId()) + "&orderId=" + encode(orderId), request);
        String token = body.path("txnToken").asText("");
        if (!"S".equals(body.path("resultInfo").path("resultStatus").asText()) || token.isBlank())
            throw new IllegalStateException("Paytm could not start checkout. Please try again later.");
        return new PaymentDtos.PaytmCheckout(config.getMerchantId(), orderId, token, amount,
                config.checkoutBaseUrl() + "/merchantpgpui/checkoutjs/merchants/" + config.getMerchantId() + ".js");
    }

    public VerifiedStatus fetchStatus(String orderId, long expectedAmountPaise) {
        requireConfigured();
        var config = properties.getPaytm();
        JsonNode body = postSigned(config.statusBaseUrl() + "/v3/order/status",
                json.valueToTree(Map.of("mid", config.getMerchantId(), "orderId", orderId)));
        String state = body.path("resultInfo").path("resultStatus").asText("");
        if (!"TXN_SUCCESS".equals(state) && !"TXN_FAILURE".equals(state)) {
            if ((body.hasNonNull("orderId") && !orderId.equals(body.path("orderId").asText()))
                    || (body.hasNonNull("mid") && !config.getMerchantId().equals(body.path("mid").asText())))
                throw new IllegalStateException("Paytm returned a mismatched merchant or order.");
            return new VerifiedStatus(orderId, "", expectedAmountPaise, "PENDING");
        }
        if (!orderId.equals(body.path("orderId").asText()) || !config.getMerchantId().equals(body.path("mid").asText()))
            throw new IllegalStateException("Paytm returned a mismatched merchant or order.");
        long amount;
        try { amount = new BigDecimal(body.path("txnAmount").asText()).movePointRight(2).longValueExact(); }
        catch (RuntimeException ex) { throw new IllegalStateException("Paytm returned an invalid amount."); }
        if (amount != expectedAmountPaise || !"INR".equals(body.path("currency").asText("INR")))
            throw new IllegalStateException("Paytm returned a mismatched amount or currency.");
        String txnId = body.path("txnId").asText("");
        if ("TXN_SUCCESS".equals(state) && (txnId.isBlank() || txnId.length() > 80))
            throw new IllegalStateException("Paytm returned an invalid transaction reference.");
        return new VerifiedStatus(orderId, txnId, amount, "TXN_SUCCESS".equals(state) ? "PAID" : "FAILED");
    }

    public boolean verifyCallback(Map<String, String> params) {
        if (!isConfigured() || !properties.getPaytm().getMerchantId().equals(params.get("MID"))) return false;
        String checksum = params.get("CHECKSUMHASH");
        if (checksum == null || checksum.isBlank() || checksum.length() > 512) return false;
        var signed = new TreeMap<>(params);
        signed.remove("CHECKSUMHASH");
        try { return PaytmChecksum.verifySignature(signed, properties.getPaytm().getMerchantKey(), checksum); }
        catch (Exception ex) { return false; }
    }

    private JsonNode postSigned(String url, JsonNode body) {
        try {
            String bodyText = json.writeValueAsString(body);
            String signature = PaytmChecksum.generateSignature(bodyText, properties.getPaytm().getMerchantKey());
            String payload = "{\"body\":" + bodyText + ",\"head\":" + json.writeValueAsString(Map.of("signature", signature)) + "}";
            var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) throw new IllegalStateException("Paytm API is temporarily unavailable.");
            JsonNode envelope = json.reader().with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(response.body());
            JsonNode result = envelope.path("body");
            String supplied = envelope.path("head").path("signature").asText("");
            if (supplied.isBlank() || supplied.length() > 512 || !validResponseSignature(response.body(), result, supplied))
                throw new IllegalStateException("Paytm response signature verification failed.");
            return result;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Paytm request interrupted.", ex);
        } catch (IllegalStateException ex) { throw ex; }
        catch (Exception ex) { throw new IllegalStateException("Unable to communicate with Paytm.", ex); }
    }

    private boolean validResponseSignature(String raw, JsonNode body, String signature) throws Exception {
        String key = properties.getPaytm().getMerchantKey();
        // Verify the exact received body; also support insignificant transport whitespace.
        try (JsonParser parser = json.createParser(raw)) {
            while (parser.nextToken() != null) {
                if (parser.currentToken() == JsonToken.FIELD_NAME && "body".equals(parser.currentName())) {
                    parser.nextToken();
                    int start = (int) parser.currentTokenLocation().getCharOffset();
                    parser.skipChildren();
                    int end = (int) parser.currentLocation().getCharOffset();
                    if (PaytmChecksum.verifySignature(raw.substring(start, end), key, signature)) return true;
                    break;
                }
            }
        }
        return PaytmChecksum.verifySignature(body.toString(), key, signature);
    }
    private void requireConfigured() { if (!isConfigured()) throw new IllegalStateException("PAYMENT_NOT_CONFIGURED"); }
    private String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    public record VerifiedStatus(String orderId, String transactionId, long amountPaise, String paymentStatus) { }
}
