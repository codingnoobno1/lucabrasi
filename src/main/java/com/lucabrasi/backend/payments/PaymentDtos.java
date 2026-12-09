package com.lucabrasi.backend.payments;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class PaymentDtos {
    private PaymentDtos() { }
    public record PaytmCheckout(String merchantId, String orderId, String txnToken, String amount, String scriptUrl) { }
    public record VerifyPaytmRequest(@NotBlank @Size(max = 40) String orderCode,
            @NotBlank @Size(max = 180) String contact) { }
}
