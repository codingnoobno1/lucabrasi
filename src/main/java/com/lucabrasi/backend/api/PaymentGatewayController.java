package com.lucabrasi.backend.api;

import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.payments.PaymentDtos;
import com.lucabrasi.backend.payments.PaytmGatewayService;
import com.lucabrasi.backend.payments.PaytmPaymentService;
import com.lucabrasi.backend.service.RazorpayGatewayService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentGatewayController {
    private final PaytmPaymentService payments;
    private final PaytmGatewayService paytm;
    private final RazorpayGatewayService razorpay;

    public PaymentGatewayController(PaytmPaymentService payments, PaytmGatewayService paytm, RazorpayGatewayService razorpay) {
        this.payments = payments;
        this.paytm = paytm;
        this.razorpay = razorpay;
    }

    @GetMapping("/providers")
    public Map<String, Object> providers() {
        return Map.of("providers", List.of(Map.of("id", "RAZORPAY", "configured", razorpay.isConfigured()),
                Map.of("id", "PAYTM", "configured", paytm.isConfigured(), "environment", paytm.environment())));
    }

    @GetMapping(value = "/checkout.js", produces = "application/javascript")
    public Resource checkoutModule() { return new ClassPathResource("static/payment-sdk/checkout.js"); }

    @PostMapping("/paytm/verify")
    public ResponseEntity<StorefrontDtos.VerifyPaymentResponse> verify(@Valid @RequestBody PaymentDtos.VerifyPaytmRequest request) {
        var result = payments.verify(request);
        return ResponseEntity.status(result.verified() ? HttpStatus.OK : HttpStatus.CONFLICT).body(result);
    }

    @PostMapping(value = {"/paytm/callback", "/paytm/webhook"}, consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<?> callback(@RequestParam MultiValueMap<String, String> values) {
        if (values.size() > 60 || values.values().stream().anyMatch(v -> v.size() != 1 || v.getFirst().length() > 4096))
            return ResponseEntity.badRequest().body(Map.of("accepted", false));
        var params = new TreeMap<>(values.toSingleValueMap());
        if (!payments.validCallback(params)) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("accepted", false));
        var result = payments.processCallback(params);
        // A valid notification is acknowledged even when its authoritative status remains pending.
        return ResponseEntity.ok(Map.of("accepted", true, "orderCode", result.orderCode(), "paymentStatus", result.paymentStatus()));
    }
}
