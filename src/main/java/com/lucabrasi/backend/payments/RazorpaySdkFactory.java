package com.lucabrasi.backend.payments;

import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import org.springframework.stereotype.Component;

/** Creates the official SDK lazily; unconfigured application startup needs no credentials. */
@Component
public class RazorpaySdkFactory {
    public RazorpayClient create(String keyId, String keySecret) throws RazorpayException {
        return new RazorpayClient(keyId, keySecret, false);
    }
}
