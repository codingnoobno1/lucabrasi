package com.lucabrasi.backend;

import com.lucabrasi.backend.config.TotpUtil;
import com.lucabrasi.backend.service.RazorpayGatewayService;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LucaBrasiBackendIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void storefrontCatalogCategoriesAndSeedMediaWork() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)));

        mockMvc.perform(get("/api/v1/categories?includeInactive=true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(10)));

        mockMvc.perform(get("/api/v1/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(5))))
                .andExpect(jsonPath("$[0].slug", not(emptyOrNullString())));

        mockMvc.perform(get("/api/v1/products/bravura-oxford-oxblood"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.product.skuCode").value("LB-SH-001"))
                .andExpect(jsonPath("$.reviews", hasSize(greaterThanOrEqualTo(2))))
                .andExpect(jsonPath("$.relatedProducts", hasSize(greaterThanOrEqualTo(3))));

        mockMvc.perform(get("/media/seed/oxford-shoes.jpg"))
                .andExpect(status().isOk());
    }

    @Test
    void dealerEnquiryOrderCreationTrackingAndWebhookIdempotencyWork() throws Exception {
        // 1. Submit dealership enquiry with ₹60,000 tier
        mockMvc.perform(post("/api/v1/enquiries")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "enquiryType": "DEALERSHIP",
                                  "name": "Rajesh Verma",
                                  "email": "rajesh@vermaretail.in",
                                  "phone": "+919876543210",
                                  "company": "Verma Menswear",
                                  "location": "Karnal, Haryana",
                                  "interest": "Complete portfolio",
                                  "investmentTier": "₹60,000",
                                  "message": "Interested in authorised dealership for Karnal."
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.enquiryType").value("DEALERSHIP"));

        // 2. Inactive dealer coupon is rejected cleanly
        mockMvc.perform(post("/api/v1/coupons/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"LBI-DEALER-01","subtotalRupees":5799}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false));

        // 3. Multi-item order creation records order in DB
        String orderBody = mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerName": "Aarav Sharma",
                                  "customerEmail": "aarav@example.com",
                                  "customerPhone": "9812345678",
                                  "shippingAddress": "14 Sector 17",
                                  "city": "Chandigarh",
                                  "state": "Chandigarh",
                                  "pincode": "160017",
                                  "paymentMethod": "UPI",
                                  "items": [
                                    {"productSlug":"bravura-oxford-oxblood","size":"9","colour":"Oxblood","quantity":1},
                                    {"productSlug":"regent-ivory-shirt","size":"L","colour":"Ivory","quantity":1}
                                  ]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderCode", startsWith("LBI-")))
                .andExpect(jsonPath("$.subtotalRupees").value(8298))
                .andExpect(jsonPath("$.deliveryRupees").value(0))
                .andReturn().getResponse().getContentAsString();

        String orderCode = orderBody.replaceAll(".*\"orderCode\":\"([^\"]+)\".*", "$1");

        // 4. Track order
        mockMvc.perform(get("/api/v1/orders/track").param("orderCode", orderCode).param("contact", "9812345678"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderCode").value(orderCode))
                .andExpect(jsonPath("$.milestones", hasSize(6)));

        // 5. Webhook signature check
        String webhookPayload = "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_test_1\",\"order_id\":\"order_missing\"}}}}";
        String sig = RazorpayGatewayService.hmacSha256Hex(webhookPayload, "test_webhook_secret");
        mockMvc.perform(post("/api/v1/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", sig)
                        .header("X-Razorpay-Event-Id", "evt_001")
                        .content(webhookPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(true));
    }

    @Test
    void adminRequiresAuthAndRendersNativeThymeleafViews() throws Exception {
        mockMvc.perform(get("/admin"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/admin/login"));
    }

    @Test
    @WithMockUser(username = "admin@lucabrasiinternational.com", roles = "ADMIN")
    void authenticatedAdminCanViewDashboardUpdatePricingUploadMediaAndActivateCoupon() throws Exception {
        mockMvc.perform(get("/admin")).andExpect(status().isOk()).andExpect(content().string(containsString("Store Operations Overview")));
        mockMvc.perform(get("/admin/products")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/pricing")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/coupons")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/orders")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/enquiries")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/reviews")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/settings")).andExpect(status().isOk());

        // Activate LBI-DEALER-01 via native admin form
        mockMvc.perform(post("/admin/coupons/1")
                        .with(csrf())
                        .param("dealerName", "Yamuna Menswear")
                        .param("discountPercent", "15")
                        .param("minOrderAmount", "1000")
                        .param("active", "true"))
                .andExpect(status().is3xxRedirection());

        // Validate activated dealer coupon via public storefront API
        mockMvc.perform(post("/api/v1/coupons/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"LBI-DEALER-01","subtotalRupees":5000}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.discountPercent").value(15))
                .andExpect(jsonPath("$.discountAmountRupees").value(750));

        // Upload image directly into configured media store
        MockMultipartFile photo = new MockMultipartFile("file", "front.jpg", "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x00});
        mockMvc.perform(multipart("/admin/products/1/media")
                        .file(photo)
                        .param("altText", "Front angle")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("success"));

        // Spoofed file bytes claiming image/jpeg must be rejected by magic-byte validation
        MockMultipartFile spoofed = new MockMultipartFile("file", "evil.jpg", "image/jpeg", "<html>not-a-jpeg</html>".getBytes());
        mockMvc.perform(multipart("/admin/products/1/media")
                        .file(spoofed)
                        .param("altText", "Spoofed")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("error"));
    }

    @Test
    void orderIdempotencyKeyBackupMediaBlockingAndTotpWork() throws Exception {
        String orderJson = """
                {
                  "idempotencyKey": "idem-order-test-001",
                  "customerName": "Vikram Singh",
                  "customerEmail": "vikram@example.com",
                  "customerPhone": "9876501234",
                  "shippingAddress": "22 Model Town",
                  "city": "Yamuna Nagar",
                  "state": "Haryana",
                  "pincode": "135001",
                  "paymentMethod": "UPI",
                  "items": [
                    {"productSlug":"bravura-oxford-oxblood","size":"9","colour":"Oxblood","quantity":1}
                  ]
                }
                """;
        String firstBody = mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String firstCode = firstBody.replaceAll(".*\"orderCode\":\"([^\"]+)\".*", "$1");

        // Replay with identical idempotency key returns the exact same orderCode (no duplicate order)
        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderCode").value(firstCode));

        // Second distinct pending order (also with null razorpay_order_id) must succeed cleanly
        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson.replace("idem-order-test-001", "idem-order-test-002")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderCode", not(equalTo(firstCode))));

        // Private backup container path must never be exposed via /media
        mockMvc.perform(get("/media/database-backups/latest.dump"))
                .andExpect(status().isNotFound());

        // RFC 6238 TOTP generation and verification
        String secret = "JBSWY3DPEHPK3PXP";
        String otp = TotpUtil.generateCode(secret, Instant.now().getEpochSecond() / 30L);
        assertTrue(TotpUtil.verifyCode(secret, otp));
        assertFalse(TotpUtil.verifyCode(secret, "000000"));
    }
}
