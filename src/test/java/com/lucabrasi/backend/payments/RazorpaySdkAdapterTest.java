package com.lucabrasi.backend.payments;

import com.lucabrasi.backend.config.AppProperties;
import com.lucabrasi.backend.service.RazorpayGatewayService;
import com.razorpay.Order;
import com.razorpay.OrderClient;
import com.razorpay.Payment;
import com.razorpay.PaymentClient;
import com.razorpay.RazorpayClient;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RazorpaySdkAdapterTest {
    private RazorpayGatewayService gateway;
    private RazorpayClient sdk;

    @Test void realSdkCanInitializeWithTheResolvedRuntimeDependencies() throws Exception {
        assertNotNull(new RazorpaySdkFactory().create("rzp_test_mock", "test-secret").orders);
    }

    @BeforeEach void setup() throws Exception {
        var properties = new AppProperties();
        properties.getRazorpay().setKeyId("rzp_test_mock");
        properties.getRazorpay().setKeySecret("test-secret");
        properties.getRazorpay().setWebhookSecret("webhook-secret");
        var factory = mock(RazorpaySdkFactory.class);
        sdk = mock(RazorpayClient.class);
        sdk.orders = mock(OrderClient.class);
        sdk.payments = mock(PaymentClient.class);
        when(factory.create(anyString(), anyString())).thenReturn(sdk);
        gateway = new RazorpayGatewayService(properties, factory);
    }

    @Test void createsAnAmountBoundInrOrderUsingTheOfficialSdk() throws Exception {
        when(sdk.orders.create(any(JSONObject.class))).thenReturn(new Order(new JSONObject(Map.of("id", "order_123", "amount", 12345, "currency", "INR"))));
        var result = gateway.createOrder(12345, "LBI_TEST", Map.of());
        assertEquals("order_123", result.orderId());
        var request = ArgumentCaptor.forClass(JSONObject.class);
        verify(sdk.orders).create(request.capture());
        assertEquals(12345, request.getValue().getLong("amount"));
        assertEquals("INR", request.getValue().getString("currency"));
    }

    @Test void rejectsAProviderOrderWithDifferentAmount() throws Exception {
        when(sdk.orders.create(any(JSONObject.class))).thenReturn(new Order(new JSONObject(Map.of("id", "order_123", "amount", 1, "currency", "INR"))));
        assertThrows(IllegalStateException.class, () -> gateway.createOrder(12345, "LBI_TEST", Map.of()));
    }

    @Test void authorizedPaymentDoesNotCountAsCaptured() throws Exception {
        when(sdk.payments.fetch("pay_123")).thenReturn(new Payment(new JSONObject(Map.of("order_id", "order_123", "amount", 12345, "currency", "INR", "status", "authorized"))));
        assertFalse(gateway.isPaymentCaptured("pay_123", "order_123", 12345));
        when(sdk.payments.fetch("pay_123")).thenReturn(new Payment(new JSONObject(Map.of("order_id", "order_123", "amount", 12345, "currency", "INR", "status", "captured"))));
        assertTrue(gateway.isPaymentCaptured("pay_123", "order_123", 12345));
        assertFalse(gateway.isPaymentCaptured("pay_123", "order_123", 99));
        assertFalse(gateway.isPaymentCaptured("../invalid", "order_123", 12345));
    }

    @Test void checkoutAndWebhookSignaturesFailClosed() {
        String signature = RazorpayGatewayService.hmacSha256Hex("order_123|pay_123", "test-secret");
        assertTrue(gateway.verifyCheckoutSignature("order_123", "pay_123", signature));
        assertFalse(gateway.verifyCheckoutSignature("order_OTHER", "pay_123", signature));
        assertFalse(gateway.verifyCheckoutSignature("order_123", "pay_123", ""));
        String payload = "{\"event\":\"payment.captured\"}";
        String hook = RazorpayGatewayService.hmacSha256Hex(payload, "webhook-secret");
        assertTrue(gateway.verifyWebhookSignature(payload, hook));
        assertFalse(gateway.verifyWebhookSignature(payload + " ", hook));
    }
}
