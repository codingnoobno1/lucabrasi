package com.lucabrasi.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucabrasi.backend.payments.PaymentDtos;
import com.lucabrasi.backend.payments.PaytmGatewayService;
import com.lucabrasi.backend.repository.CustomerOrderRepository;
import com.lucabrasi.backend.repository.DealerCouponRepository;
import com.lucabrasi.backend.repository.PaymentEventRepository;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.TestExecutionListeners(listeners=com.lucabrasi.backend.InventoryFixtureListener.class,mergeMode=org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PaymentGatewayIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired CustomerOrderRepository orders;
    @Autowired DealerCouponRepository coupons;
    @Autowired PaymentEventRepository events;
    @MockitoBean PaytmGatewayService gateway;

    @BeforeEach void environment() { when(gateway.environment()).thenReturn("STAGING"); }

    @Test void disabledPaytmCannotCreateAPaymentOrderAndDefaultsRemainCompatible() throws Exception {
        mvc.perform(get("/api/v1/payments/checkout.js")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/javascript"));
        long before = orders.count();
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(request("PAYTM", "disabled-paytm")))
                .andExpect(status().isServiceUnavailable());
        assertEquals(before, orders.count());
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(request(null, "default-razorpay")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.paymentProvider").value("RAZORPAY"))
                .andExpect(jsonPath("$.paymentConfigured").value(false)).andExpect(jsonPath("$.paytm").isEmpty());
        mvc.perform(get("/api/v1/payments/providers")).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("merchantKey"))));
    }

    @Test void verifiedPaymentIsAppliedOnceAndLateFailureOrRefundCannotBeDowngraded() throws Exception {
        enablePaytm();
        var coupon = coupons.findByCodeIgnoreCase("LBI-DEALER-01").orElseThrow();
        coupon.setActive(true);
        coupons.save(coupon);
        int previousUses = coupon.getUsageCount();
        String body = request("PAYTM", "paytm-success") .replace("\"couponCode\":null", "\"couponCode\":\"LBI-DEALER-01\"");
        String response = mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.paymentProvider").value("PAYTM"))
                .andExpect(jsonPath("$.paymentConfigured").value(true)).andExpect(jsonPath("$.razorpayOrderId").isEmpty())
                .andExpect(jsonPath("$.paytm.txnToken").value("test-session-token"))
                .andReturn().getResponse().getContentAsString();
        String code = json.readTree(response).path("orderCode").asText();
        var order = orders.findByOrderCodeIgnoreCase(code).orElseThrow();
        String providerOrderId = order.getProviderOrderId();
        when(gateway.fetchStatus(providerOrderId, order.getTotalPaise())).thenReturn(
                new PaytmGatewayService.VerifiedStatus(providerOrderId, "TXN_SUCCESS_1", order.getTotalPaise(), "PAID"));
        String verify = json.writeValueAsString(Map.of("orderCode", code, "contact", "sdk@example.test"));
        mvc.perform(post("/api/v1/payments/paytm/verify").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("orderCode", code, "contact", "wrong@example.test"))))
                .andExpect(status().isBadRequest());
        verify(gateway, never()).fetchStatus(anyString(), anyLong());
        for (int i = 0; i < 2; i++) mvc.perform(post("/api/v1/payments/paytm/verify").contentType(MediaType.APPLICATION_JSON).content(verify))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(true));
        assertEquals(previousUses + 1, coupons.findById(coupon.getId()).orElseThrow().getUsageCount());
        assertEquals("TXN_SUCCESS_1", orders.findById(order.getId()).orElseThrow().getProviderPaymentId());
        long auditCount = events.count();
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.paymentConfigured").value(false))
                .andExpect(jsonPath("$.paytm").isEmpty());
        verify(gateway, times(1)).createTransaction(anyString(), anyLong());
        when(gateway.fetchStatus(providerOrderId, order.getTotalPaise())).thenReturn(
                new PaytmGatewayService.VerifiedStatus(providerOrderId, "TXN_FAILURE_OLD", order.getTotalPaise(), "FAILED"));
        mvc.perform(post("/api/v1/payments/paytm/verify").contentType(MediaType.APPLICATION_JSON).content(verify))
                .andExpect(status().isOk()).andExpect(jsonPath("$.paymentStatus").value("PAID"));
        assertEquals(auditCount, events.count());
        order = orders.findById(order.getId()).orElseThrow();
        order.setPaymentStatus("REFUNDED");
        orders.saveAndFlush(order);
        when(gateway.fetchStatus(providerOrderId, order.getTotalPaise())).thenReturn(
                new PaytmGatewayService.VerifiedStatus(providerOrderId, "TXN_SUCCESS_1", order.getTotalPaise(), "PAID"));
        mvc.perform(post("/api/v1/payments/paytm/verify").contentType(MediaType.APPLICATION_JSON).content(verify))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.paymentStatus").value("REFUNDED"));
        assertEquals(previousUses + 1, coupons.findById(coupon.getId()).orElseThrow().getUsageCount());
    }

    @Test void rejectsUnsignedDuplicateAndCrossProviderRequests() throws Exception {
        enablePaytm();
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(request("PAYTM", "provider-check")))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(request("RAZORPAY", "provider-check")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/payments/paytm/callback").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("MID", "TESTMID123").param("ORDERID", "arbitrary").param("STATUS", "TXN_SUCCESS"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/payments/paytm/callback").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("ORDERID", "first", "second"))
                .andExpect(status().isBadRequest());
        verify(gateway, never()).fetchStatus(anyString(), anyLong());
    }

    @Test void callbackSuccessStillNeedsAuthoritativeStatus() throws Exception {
        enablePaytm();
        String response = mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(request("PAYTM", "callback-check")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        var order = orders.findByOrderCodeIgnoreCase(json.readTree(response).path("orderCode").asText()).orElseThrow();
        when(gateway.verifyCallback(anyMap())).thenReturn(true);
        when(gateway.fetchStatus(order.getProviderOrderId(), order.getTotalPaise())).thenReturn(
                new PaytmGatewayService.VerifiedStatus(order.getProviderOrderId(), "", order.getTotalPaise(), "PENDING"));
        mvc.perform(post("/api/v1/payments/paytm/webhook").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("MID", "TESTMID123").param("ORDERID", order.getProviderOrderId())
                        .param("STATUS", "TXN_SUCCESS").param("CHECKSUMHASH", "fixture-checksum"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.paymentStatus").value("PENDING"));
        assertEquals("PENDING", orders.findById(order.getId()).orElseThrow().getPaymentStatus());
        var event = events.findAll().stream().filter(e -> "PAYTM".equals(e.getPaymentProvider())).findFirst().orElseThrow();
        assertFalse(event.getPayloadJson().contains("CHECKSUMHASH"));
        assertFalse(event.getPayloadJson().contains("txnToken"));
        assertFalse(event.getPayloadJson().contains("sdk@example.test"));
    }

    private void enablePaytm() {
        when(gateway.isConfigured()).thenReturn(true);
        when(gateway.environment()).thenReturn("STAGING");
        when(gateway.createTransaction(anyString(), anyLong())).thenAnswer(invocation -> new PaymentDtos.PaytmCheckout(
                "TESTMID123", invocation.getArgument(0), "test-session-token", BigDecimal.valueOf(invocation.getArgument(1), 2).toPlainString(),
                "https://securestage.paytmpayments.com/merchantpgpui/checkoutjs/merchants/TESTMID123.js"));
    }

    private String request(String provider, String key) throws Exception {
        var body = json.createObjectNode();
        body.put("customerName", "SDK Test Customer"); body.put("customerEmail", "sdk@example.test");
        body.put("customerPhone", "9876543210"); body.put("shippingAddress", "SDK Test Address");
        body.put("city", "Yamuna Nagar"); body.put("state", "Haryana"); body.put("pincode", "135001");
        body.put("paymentMethod", "UPI"); body.put("idempotencyKey", key); body.putNull("couponCode");
        if (provider != null) body.put("paymentProvider", provider);
        body.putArray("items").addObject().put("productSlug", "bravura-oxford-oxblood").put("size", "9").put("colour", "Oxblood").put("quantity", 1);
        return json.writeValueAsString(body);
    }
}
