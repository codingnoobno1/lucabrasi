package com.lucabrasi.backend.payment;

import java.util.Map;

/**
 * Boundary between commerce operations and a payment provider.
 * Implementations must not expose provider credentials to callers.
 */
public interface PaymentGateway {
    boolean isConfigured();

    String keyId();

    ProviderOrder createOrder(long amountPaise, String receipt, Map<String, String> notes);

    boolean verifyCheckoutSignature(String orderId, String paymentId, String suppliedSignature);

    boolean verifyWebhookSignature(String rawPayload, String suppliedSignature);

    boolean isPaymentCaptured(String paymentId, String expectedOrderId, long expectedAmountPaise);

    record ProviderOrder(String orderId, long amountPaise, String currency) {}
}
