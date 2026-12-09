package com.lucabrasi.backend.payments;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucabrasi.backend.config.AppProperties;
import com.paytm.pg.merchant.PaytmChecksum;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PaytmGatewayServiceTest {
    private static final String KEY = "0123456789abcdef";
    private final ObjectMapper json = new ObjectMapper();
    private AppProperties properties;
    private HttpClient http;
    private PaytmGatewayService gateway;

    @BeforeEach void setup() {
        properties = new AppProperties();
        properties.getPaytm().setEnabled(true);
        properties.getPaytm().setMerchantId("TESTMID123");
        properties.getPaytm().setMerchantKey(KEY);
        http = mock(HttpClient.class);
        gateway = new PaytmGatewayService(properties, json, http);
    }

    @Test void signsExactCheckoutBodyAndUsesPaiseWithoutRounding() throws Exception {
        respond(json.valueToTree(Map.of("resultInfo", Map.of("resultStatus", "S"), "txnToken", "test-token")), false);
        var checkout = gateway.createTransaction("LBI_TEST_1", 19999);
        assertEquals("199.99", checkout.amount());
        assertTrue(checkout.scriptUrl().startsWith("https://securestage.paytmpayments.com/"));
        var captor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(captor.capture(), any(HttpResponse.BodyHandler.class));
        var request = captor.getValue();
        assertEquals("securestage.paytmpayments.com", request.uri().getHost());
        var text = bodyText(request);
        var payload = json.readTree(text);
        assertEquals("199.99", payload.path("body").path("txnAmount").path("value").asText());
        assertEquals("WEBSTAGING", payload.path("body").path("websiteName").asText());
        assertTrue(PaytmChecksum.verifySignature(payload.path("body").toString(), KEY, payload.path("head").path("signature").asText()));
        assertFalse(text.contains(KEY));
    }

    @Test void rejectsTamperedProviderBody() throws Exception {
        respond(success(), true);
        assertThrows(IllegalStateException.class, () -> gateway.fetchStatus("LBI_TEST_1", 10000));
    }

    @Test void checksMerchantOrderAmountCurrencyAndTransactionReference() throws Exception {
        for (var mismatch : Map.of("mid", "OTHER", "orderId", "OTHER", "txnAmount", "99.99", "currency", "USD", "txnId", "").entrySet()) {
            var body = success();
            body.put(mismatch.getKey(), mismatch.getValue());
            respond(body, false);
            assertThrows(IllegalStateException.class, () -> gateway.fetchStatus("LBI_TEST_1", 10000), mismatch.getKey());
        }
        respond(success(), false);
        assertEquals("PAID", gateway.fetchStatus("LBI_TEST_1", 10000).paymentStatus());
    }

    @Test void pendingOrNoRecordNeverConfirmsPayment() throws Exception {
        respond(json.valueToTree(Map.of("resultInfo", Map.of("resultStatus", "NO_RECORD_FOUND"))), false);
        assertEquals("PENDING", gateway.fetchStatus("LBI_TEST_1", 10000).paymentStatus());
    }

    @Test void verifiesCallbackChecksumAndMerchant() throws Exception {
        var params = new TreeMap<>(Map.of("MID", "TESTMID123", "ORDERID", "LBI_TEST_1", "STATUS", "TXN_SUCCESS"));
        params.put("CHECKSUMHASH", PaytmChecksum.generateSignature(params, KEY));
        assertTrue(gateway.verifyCallback(params));
        params.put("STATUS", "TXN_FAILURE");
        assertFalse(gateway.verifyCallback(params));
        params.put("MID", "OTHER");
        assertFalse(gateway.verifyCallback(params));
        verifyNoInteractions(http);
    }

    @Test void disabledGatewayAndProductionHttpFailBeforeNetwork() {
        properties.getPaytm().setEnabled(false);
        assertFalse(gateway.isConfigured());
        assertThrows(IllegalStateException.class, () -> gateway.createTransaction("LBI_TEST_1", 100));
        properties.getPaytm().setEnabled(true);
        properties.getPaytm().setEnvironment(AppProperties.Paytm.Environment.PRODUCTION);
        assertThrows(IllegalStateException.class, () -> gateway.createTransaction("LBI_TEST_1", 100));
        assertEquals("DEFAULT", properties.getPaytm().resolvedWebsiteName());
        verifyNoInteractions(http);
    }

    @Test void interruptedRequestRetainsInterruptSignal() throws Exception {
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenThrow(new InterruptedException());
        try {
            assertThrows(IllegalStateException.class, () -> gateway.createTransaction("LBI_TEST_1", 100));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally { Thread.interrupted(); }
    }

    private com.fasterxml.jackson.databind.node.ObjectNode success() {
        return json.valueToTree(Map.of("mid", "TESTMID123", "orderId", "LBI_TEST_1", "txnAmount", "100.00",
                "txnId", "TXN123", "currency", "INR", "resultInfo", Map.of("resultStatus", "TXN_SUCCESS")));
    }

    @SuppressWarnings("unchecked")
    private void respond(JsonNode body, boolean tamper) throws Exception {
        String signature = PaytmChecksum.generateSignature(body.toString(), KEY);
        if (tamper) ((com.fasterxml.jackson.databind.node.ObjectNode) body).put("txnAmount", "0.01");
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn(json.writeValueAsString(Map.of("body", body, "head", Map.of("signature", signature))));
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);
    }

    private String bodyText(HttpRequest request) {
        var complete = new CompletableFuture<String>();
        var bytes = new ByteArrayOutputStream();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<ByteBuffer>() {
            public void onSubscribe(Flow.Subscription subscription) { subscription.request(Long.MAX_VALUE); }
            public void onNext(ByteBuffer data) { byte[] chunk = new byte[data.remaining()]; data.get(chunk); bytes.writeBytes(chunk); }
            public void onError(Throwable failure) { complete.completeExceptionally(failure); }
            public void onComplete() { complete.complete(bytes.toString(StandardCharsets.UTF_8)); }
        });
        return complete.join();
    }
}
