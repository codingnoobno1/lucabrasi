package com.lucabrasi.backend;

import com.lucabrasi.backend.config.TotpUtil;
import com.lucabrasi.backend.repository.BrandPartnerRepository;
import com.lucabrasi.backend.repository.CollabRequestRepository;
import com.lucabrasi.backend.repository.CustomerOrderRepository;
import com.lucabrasi.backend.repository.DeliveryPartnerRepository;
import com.lucabrasi.backend.repository.RefundRequestRepository;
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

@org.springframework.test.context.TestExecutionListeners(listeners=com.lucabrasi.backend.InventoryFixtureListener.class,mergeMode=org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LucaBrasiBackendIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private BrandPartnerRepository brandPartnerRepository;

    @Autowired
    private DeliveryPartnerRepository deliveryPartnerRepository;

    @Autowired
    private CustomerOrderRepository orderRepository;

    @Autowired
    private CollabRequestRepository collabRequestRepository;

    @Autowired
    private RefundRequestRepository refundRequestRepository;

    @Autowired
    private com.lucabrasi.backend.repository.ProductRepository productRepository;

    @Autowired
    private com.lucabrasi.backend.repository.ProductReviewRepository productReviewRepository;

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
        mockMvc.perform(get("/api/v1/orders/track").param("orderCode", orderCode))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/orders/track").param("orderCode", orderCode).param("contact", "---"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/orders/track").param("orderCode", orderCode).param("contact", "aarav@example.com"))
                .andExpect(status().isOk());

        // 5. Webhook signature check
        String incompleteWebhook = "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_test_1\",\"order_id\":\"order_missing\"}}}}";
        String incompleteSig = RazorpayGatewayService.hmacSha256Hex(incompleteWebhook, "test_webhook_secret");
        mockMvc.perform(post("/api/v1/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", incompleteSig)
                        .content(incompleteWebhook))
                .andExpect(status().isUnauthorized());
        String webhookPayload = "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_test_1\",\"order_id\":\"order_missing\",\"amount\":100,\"currency\":\"INR\"}}}}";
        String sig = RazorpayGatewayService.hmacSha256Hex(webhookPayload, "test_webhook_secret");
        mockMvc.perform(post("/api/v1/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", sig)
                        .header("X-Razorpay-Event-Id", "evt_001")
                        .content(webhookPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(true));

        var order = orderRepository.findByOrderCodeIgnoreCase(orderCode).orElseThrow();
        order.setRazorpayOrderId("order_capture_test");
        orderRepository.saveAndFlush(order);
        String captured = "{\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_capture_test\",\"order_id\":\"order_capture_test\",\"amount\":829800,\"currency\":\"INR\"}}}}";
        String capturedSig = RazorpayGatewayService.hmacSha256Hex(captured, "test_webhook_secret");
        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(post("/api/v1/payments/webhook")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("X-Razorpay-Signature", capturedSig)
                            .header("X-Razorpay-Event-Id", "evt_capture_test")
                            .content(captured))
                    .andExpect(status().isOk());
        }
        assertEquals("PAID", orderRepository.findByOrderCodeIgnoreCase(orderCode).orElseThrow().getPaymentStatus());
        order = orderRepository.findByOrderCodeIgnoreCase(orderCode).orElseThrow();
        order.setPaymentStatus("REFUNDED");
        orderRepository.saveAndFlush(order);
        mockMvc.perform(post("/api/v1/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", capturedSig)
                        .header("X-Razorpay-Event-Id", "evt_capture_delayed")
                        .content(captured))
                .andExpect(status().isOk());
        assertEquals("REFUNDED", orderRepository.findByOrderCodeIgnoreCase(orderCode).orElseThrow().getPaymentStatus());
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
        mockMvc.perform(get("/admin")).andExpect(status().isOk()).andExpect(content().string(containsString("Your operations, at a glance")));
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

    @Test
    @WithMockUser(username = "admin@lucabrasiinternational.com", roles = "ADMIN")
    void brandPartnersDeliveryPartnersOrderAcceptCollabAndRefundPoliciesWorkEndToEnd() throws Exception {
        // 1. All new Main Admin & Partner Preview views render cleanly
        mockMvc.perform(get("/admin/brand-partners")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/delivery-partners")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/collabs")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/refunds")).andExpect(status().isOk());
        mockMvc.perform(get("/brand-partner")).andExpect(status().isOk());
        mockMvc.perform(get("/delivery-partner")).andExpect(status().isOk());

        // 2. Public Refund Policies API exposes seeded V4 policies
        mockMvc.perform(get("/api/v1/policies/refunds"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(3))))
                .andExpect(jsonPath("$[0].policyCode", not(emptyOrNullString())));

        // 3. Onboard Brand Partner & Delivery Partner for PIN prefix 135
        mockMvc.perform(post("/admin/brand-partners/save")
                        .with(csrf())
                        .param("businessName", "Yamuna Menswear Hub")
                        .param("contactName", "Sandeep Verma")
                        .param("email", "hub.yamuna@partner.in")
                        .param("phone", "9812000111")
                        .param("city", "Yamuna Nagar")
                        .param("state", "Haryana")
                        .param("pincode", "135001")
                        .param("tier", "PREFERRED_60K")
                        .param("commissionPercent", "12")
                        .param("serviceablePincodes", "135")
                        .param("portalPassword", "PartnerPass#2026"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("success"));

        mockMvc.perform(post("/admin/delivery-partners/save")
                        .with(csrf())
                        .param("fullName", "Rohit Express Rider")
                        .param("email", "rohit.rider@lucabrasi.in")
                        .param("phone", "9812000222")
                        .param("vehicleType", "BIKE")
                        .param("hubCity", "Yamuna Nagar")
                        .param("serviceablePincodes", "135, 133")
                        .param("codLimitRupees", "30000")
                        .param("portalPassword", "RiderPass#2026"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("success"));

        // 4. Location availability API recognizes both local Delivery Rider & Brand Partner Hub for 135001
        mockMvc.perform(get("/api/v1/serviceability").param("pincode", "135001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceable").value(true))
                .andExpect(jsonPath("$.localExpressDelivery").value(true))
                .andExpect(jsonPath("$.deliveryPartners", hasItem(containsString("Rohit Express Rider"))))
                .andExpect(jsonPath("$.nearbyBrandPartners", hasItem(containsString("Yamuna Menswear Hub"))));

        // 5. Public Collab Request submission & Admin acceptance
        String collabResp = mockMvc.perform(post("/api/v1/collabs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "requesterName": "Kabir Malhotra",
                                  "brandOrHandle": "@kabirmensstyle",
                                  "email": "kabir@stylecollab.in",
                                  "phone": "9811122334",
                                  "city": "Chandigarh",
                                  "collabType": "INFLUENCER_STYLE",
                                  "proposedBudgetOrTier": "Wedding Edit Reel Series",
                                  "proposalSummary": "Co-branded autumn footwear & tailored blazer lookbook shoot across Chandigarh."
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.requestCode", startsWith("CLB-")))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        String collabCode = collabResp.replaceAll(".*\"requestCode\":\"([^\"]+)\".*", "$1");
        var collab = collabRequestRepository.findByRequestCodeIgnoreCase(collabCode).orElseThrow();

        mockMvc.perform(post("/admin/collabs/" + collab.getId() + "/decide")
                        .with(csrf())
                        .param("status", "ACCEPTED")
                        .param("adminDecisionNote", "Approved for Wedding Edit campaign"))
                .andExpect(status().is3xxRedirection());
        assertEquals("ACCEPTED", collabRequestRepository.findById(collab.getId()).orElseThrow().getStatus());

        // 6. Order creation -> Main Admin Accept -> Assign Brand & Delivery Partners -> OTP Verified Delivery -> Refund
        String ordBody = mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "idempotencyKey": "idem-partner-flow-001",
                                  "customerName": "Rohan Kapoor",
                                  "customerEmail": "rohan@example.com",
                                  "customerPhone": "9811223344",
                                  "shippingAddress": "88 Model Town",
                                  "city": "Yamuna Nagar",
                                  "state": "Haryana",
                                  "pincode": "135001",
                                  "paymentMethod": "UPI",
                                  "items": [
                                    {"productSlug":"bravura-oxford-oxblood","size":"9","colour":"Oxblood","quantity":1}
                                  ]
                                }
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String orderCode = ordBody.replaceAll(".*\"orderCode\":\"([^\"]+)\".*", "$1");
        var order = orderRepository.findByOrderCodeIgnoreCase(orderCode).orElseThrow();
        var bp = brandPartnerRepository.findByEmailIgnoreCase("hub.yamuna@partner.in").orElseThrow();
        var dp = deliveryPartnerRepository.findByEmailIgnoreCase("rohit.rider@lucabrasi.in").orElseThrow();

        mockMvc.perform(post("/admin/orders/" + order.getId() + "/accept").with(csrf()))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(post("/admin/orders/" + order.getId() + "/assign")
                        .with(csrf())
                        .param("brandPartnerId", String.valueOf(bp.getId()))
                        .param("deliveryPartnerId", String.valueOf(dp.getId())))
                .andExpect(status().is3xxRedirection());

        order = orderRepository.findById(order.getId()).orElseThrow();
        assertEquals("ACCEPTED", order.getAcceptanceStatus());
        assertNotNull(order.getDeliveryOtp());
        assertEquals(6, order.getDeliveryOtp().length());

        // Delivery completion via OTP
        mockMvc.perform(post("/delivery-partner/orders/" + order.getId() + "/action")
                        .with(csrf())
                        .param("action", "DELIVERED")
                        .param("deliveryOtp", order.getDeliveryOtp())
                        .param("proofNote", "Handed to customer at Model Town gate"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("success"));
        assertEquals("DELIVERED", orderRepository.findById(order.getId()).orElseThrow().getDeliveryStatus());

        // Customer submits refund request -> Admin approves & marks REFUNDED -> Order flips to REFUNDED
        String refundResp = mockMvc.perform(post("/api/v1/orders/" + orderCode + "/refund-request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "contact": "rohan@example.com",
                                  "requestType": "REFUND",
                                  "reason": "Need size exchange/refund under 7-day policy",
                                  "policyCode": "POL-FOOTWEAR-7D"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.refundCode", startsWith("RFD-")))
                .andReturn().getResponse().getContentAsString();
        String refundCode = refundResp.replaceAll(".*\"refundCode\":\"([^\"]+)\".*", "$1");
        var rr = refundRequestRepository.findByRefundCodeIgnoreCase(refundCode).orElseThrow();

        mockMvc.perform(post("/admin/refunds/requests/" + rr.getId() + "/decide")
                        .with(csrf())
                        .param("status", "REFUNDED")
                        .param("approvedAmountRupees", String.valueOf(order.getTotalRupees()))
                        .param("adminNote", "QC passed & refunded via UPI"))
                .andExpect(status().is3xxRedirection());
        assertEquals("REFUNDED", orderRepository.findById(order.getId()).orElseThrow().getPaymentStatus());
    }

    @Test
    @WithMockUser(username = "hub.yamuna@partner.in", roles = "BRAND_PARTNER")
    void brandPartnerRoleCannotAccessMainAdminButCanOpenBrandPortal() throws Exception {
        mockMvc.perform(get("/admin")).andExpect(status().isForbidden());
        mockMvc.perform(get("/brand-partner")).andExpect(status().isOk());
        mockMvc.perform(get("/delivery-partner")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "rohit.rider@lucabrasi.in", roles = "DELIVERY_PARTNER")
    void deliveryPartnerRoleCannotAccessMainAdminButCanOpenDeliveryPortal() throws Exception {
        mockMvc.perform(get("/admin")).andExpect(status().isForbidden());
        mockMvc.perform(get("/delivery-partner")).andExpect(status().isOk());
        mockMvc.perform(get("/brand-partner")).andExpect(status().isForbidden());
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    @WithMockUser(username = "missing-profile@example.test", roles = "BRAND_PARTNER")
    void brandPartnerWithoutProfileCannotSeeOtherCollaborationRequests() throws Exception {
        var request = new com.lucabrasi.backend.domain.CollabRequest();
        request.setRequestCode("T-" + java.util.UUID.randomUUID());
        request.setRequesterName("Test requester");
        request.setBrandOrHandle("Test brand");
        request.setEmail("other@example.test");
        request.setProposalSummary("Private proposal");
        collabRequestRepository.saveAndFlush(request);

        mockMvc.perform(get("/brand-partner"))
                .andExpect(status().isForbidden())
                .andExpect(content().string(not(containsString("Private proposal"))));
    }

    @Test
    @WithMockUser(roles = "CATALOG_EDITOR")
    void catalogEditorCannotAccessOperationalOrSettingsRoutes() throws Exception {
        mockMvc.perform(get("/admin/products")).andExpect(status().isOk());
        mockMvc.perform(get("/admin"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Recent Orders"))));
        mockMvc.perform(get("/admin/orders")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/settings")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "OPERATIONS")
    void operationsCannotAccessCatalogOrSettingsRoutes() throws Exception {
        mockMvc.perform(get("/admin/orders")).andExpect(status().isOk());
        mockMvc.perform(get("/admin"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Manage Daily Offers"))));
        mockMvc.perform(get("/admin/products")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/settings")).andExpect(status().isForbidden());
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    @WithMockUser(roles = "ADMIN")
    void reviewListUsesBoundedPages() throws Exception {
        var product = productRepository.findBySlugIgnoreCase("bravura-oxford-oxblood").orElseThrow();
        for (int i = 0; i < 26; i++) {
            var review = new com.lucabrasi.backend.domain.ProductReview();
            review.setProduct(product);
            review.setReviewerName("Test reviewer");
            review.setRating(5);
            review.setComment("Pagination test");
            productReviewRepository.save(review);
        }
        productReviewRepository.flush();

        mockMvc.perform(get("/admin/reviews"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("reviews", hasSize(25)))
                .andExpect(content().string(containsString("Next")));
        mockMvc.perform(get("/admin/reviews").param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(model().attribute("reviews", not(empty())))
                .andExpect(content().string(containsString("Previous")));
    }

    @Test
    @WithMockUser(username = "admin@lucabrasiinternational.com", roles = "ADMIN")
    void socialLinksAndTarunOwnerProfileExposeInStoreConfigAndSaveFromAdmin() throws Exception {
        // 1. Seeded V5 Tarun founder profile and social links are returned by /api/v1/store/config
        mockMvc.perform(get("/api/v1/store/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerName").value("Tarun"))
                .andExpect(jsonPath("$.ownerTitle", containsString("Founder")))
                .andExpect(jsonPath("$.ownerDescription", containsString("Tarun")))
                .andExpect(jsonPath("$.instagramUrl", containsString("instagram.com")))
                .andExpect(jsonPath("$.facebookUrl", containsString("facebook.com")))
                .andExpect(jsonPath("$.linkedinUrl", containsString("linkedin.com")));

        // 2. Admin can update social links, owner bio, and upload a profile photo directly via /admin/settings
        MockMultipartFile ownerPhoto = new MockMultipartFile(
                "ownerPhotoFile", "tarun.jpg", "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x00});
        mockMvc.perform(multipart("/admin/settings")
                        .file(ownerPhoto)
                        .with(csrf())
                        .param("brandName", "Luca Brasi International")
                        .param("address", "218, Lakshmi Garden, Yamuna Nagar, Haryana")
                        .param("email", "lucabrasiinternational@gmail.com")
                        .param("whatsappNumber", "919999999999")
                        .param("supportPhone", "+91 99999 99999")
                        .param("supportHours", "Mon - Sat, 10 AM - 7 PM")
                        .param("activeThemeId", "royal-blue-prestige")
                        .param("freeDeliveryThreshold", "2999")
                        .param("flatDeliveryFee", "149")
                        .param("defaultOfferTitle", "Launch Offer")
                        .param("instagramUrl", "https://www.instagram.com/lucabrasi_official/")
                        .param("facebookUrl", "https://www.facebook.com/lucabrasi_official/")
                        .param("linkedinUrl", "https://www.linkedin.com/in/tarun-lucabrasi/")
                        .param("ownerName", "Tarun")
                        .param("ownerTitle", "Founder & Managing Director")
                        .param("ownerDescription", "Tarun leads Luca Brasi International from Yamuna Nagar with a focus on leather craftsmanship."))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("success"));

        mockMvc.perform(get("/api/v1/store/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.instagramUrl").value("https://www.instagram.com/lucabrasi_official/"))
                .andExpect(jsonPath("$.linkedinUrl").value("https://www.linkedin.com/in/tarun-lucabrasi/"))
                .andExpect(jsonPath("$.ownerPhotoUrl", startsWith("/media/brand/")));
    }
}
