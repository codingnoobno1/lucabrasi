package com.lucabrasi.backend;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.customer.CustomerMailService;
import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.domain.DeliveryPartner;
import com.lucabrasi.backend.repository.*;
import com.lucabrasi.backend.service.OrderService;
import com.lucabrasi.backend.service.PartnerOperationsService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Rider capacity, cash settlements, partner performance and portal, reviews, product checklist, drafts, bulk accept. */
@org.springframework.test.context.TestExecutionListeners(listeners = InventoryFixtureListener.class,
        mergeMode = org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "admin@lucabrasiinternational.com", roles = "ADMIN")
class RemainingFeaturesIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired OrderService orders;
    @Autowired PartnerOperationsService partners;
    @Autowired CustomerOrderRepository orderRepository;
    @Autowired DeliveryPartnerRepository riders;
    @Autowired ProductReviewRepository reviews;
    @Autowired ProductRepository products;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @MockitoBean CustomerMailService mail;

    @BeforeEach
    void mailReady() {
        when(mail.isConfigured()).thenReturn(true);
        when(mail.sendPlain(anyString(), anyString(), anyString())).thenReturn(true);
    }

    CustomerOrder order() {
        var r = orders.createOrder(new StorefrontDtos.CreateOrderRequest("Karan Sethi", "karan@example.test", "9811000000", "1 Test Road",
                "Yamuna Nagar", "Haryana", "135001", "UPI", null, UUID.randomUUID().toString(),
                List.of(new StorefrontDtos.OrderItemRequest("bravura-oxford-oxblood", "9", "Oxblood", 1)), null));
        return orderRepository.findByOrderCodeIgnoreCase(r.orderCode()).orElseThrow();
    }

    DeliveryPartner rider() {
        return partners.saveDeliveryPartner(null, "Cap Rider", "cap-" + UUID.randomUUID().toString().substring(0, 6) + "@example.test",
                "9812000000", "BIKE", "Yamuna Nagar", "135", 1_000_000, true, "", null);
    }

    @Test
    void ridersCannotTakeMoreStopsThanTheirCapacity() throws Exception {
        DeliveryPartner r = rider();
        partners.setRiderCapacity(r.getId(), 1);
        partners.assignPartnersToOrder(order().getId(), null, r.getId(), "admin");
        CustomerOrder second = order();
        var ex = assertThrows(IllegalArgumentException.class, () -> partners.assignPartnersToOrder(second.getId(), null, r.getId(), "admin"));
        assertTrue(ex.getMessage().contains("Full"));
        mvc.perform(get("/admin/delivery-partners"))
                .andExpect(content().string(containsString("1 / 1 stops")))
                .andExpect(content().string(containsString("Cash awaiting settlement")));
        mvc.perform(get("/admin/dispatch").param("orderId", second.getId().toString()).param("status", "ALL"))
                .andExpect(content().string(containsString("Full: 1 of 1 open stops")));
    }

    @Test
    void cashCanBeSettledInPartsWithAHistory() throws Exception {
        DeliveryPartner r = rider();
        var stored = riders.findById(r.getId()).orElseThrow();
        stored.setCodCollectedRupees(5000);
        riders.save(stored);
        mvc.perform(post("/admin/delivery-partners/" + r.getId() + "/settle-cod").with(csrf()).param("amountRupees", "3000"))
                .andExpect(flash().attribute("success", containsString("Still held: ₹2000")));
        mvc.perform(post("/admin/delivery-partners/" + r.getId() + "/settle-cod").with(csrf()).param("amountRupees", "9000"))
                .andExpect(flash().attributeExists("error"));
        assertEquals(2000, riders.findById(r.getId()).orElseThrow().getCodCollectedRupees());
        mvc.perform(get("/admin/payments").param("period", "all"))
                .andExpect(content().string(containsString("Cap Rider")))
                .andExpect(content().string(containsString("₹3000")));
    }

    @Test
    void brandPartnersShowPerformanceAndThePortalShowsItemsAndEarnings() throws Exception {
        String email = "hub-" + UUID.randomUUID().toString().substring(0, 6) + "@example.test";
        var bp = partners.saveBrandPartner(null, "Perf Hub", "Owner", email, "9812000111", "Yamuna Nagar", "", "135001",
                "STARTER_35K", null, 10, "135", null, "", null);
        DeliveryPartner r = rider();
        CustomerOrder o = partners.assignPartnersToOrder(order().getId(), bp.getId(), r.getId(), "admin");
        partners.deliveryPartnerOrderAction(o.getId(), r.getEmail(), false, "DELIVERED", o.getDeliveryOtp(), null, (int) o.getTotalRupees());
        mvc.perform(get("/admin/brand-partners"))
                .andExpect(content().string(containsString("Next settlement")))
                .andExpect(content().string(containsString("1 orders · 1 delivered")))
                .andExpect(content().string(containsString("₹" + (o.getTotalRupees() / 10))));
        mvc.perform(get("/brand-partner").with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                        .user(email).roles("BRAND_PARTNER")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Earnings this cycle")))
                .andExpect(content().string(containsString("Bravura")))
                .andExpect(content().string(containsString("Need help?")));
    }

    @Test
    void reviewsHaveAwaitingAndReportedQueuesWithModerationNotes() throws Exception {
        mvc.perform(post("/api/v1/products/bravura-oxford-oxblood/reviews").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reviewerName\":\"Aarav\",\"rating\":2,\"title\":\"Loose\",\"comment\":\"Sizing runs large on these shoes.\"}"))
                .andExpect(status().isCreated());
        var review = reviews.findAll().stream().filter(x -> "Loose".equals(x.getTitle())).findFirst().orElseThrow();
        mvc.perform(get("/admin/reviews").param("visibility", "AWAITING")).andExpect(content().string(containsString("Sizing runs large")));
        mvc.perform(post("/api/v1/products/bravura-oxford-oxblood/reviews/" + review.getId() + "/report")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Spam link\"}"))
                .andExpect(status().isAccepted());
        mvc.perform(get("/admin/reviews").param("visibility", "REPORTED").param("rating", "2"))
                .andExpect(content().string(containsString("Spam link")));
        mvc.perform(post("/admin/reviews/" + review.getId() + "/moderate").with(csrf()).param("publish", "false").param("note", "Off-topic"))
                .andExpect(flash().attributeExists("success"));
        var saved = reviews.findById(review.getId()).orElseThrow();
        assertFalse(saved.getApproved());
        assertEquals("Off-topic", saved.getModerationNote());
        assertEquals(0, saved.getReportCount());
        assertNotNull(saved.getModeratedAt());
        mvc.perform(post("/api/v1/products/bravura-oxford-oxblood/reviews/" + review.getId() + "/report")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void productEditorShowsTheRequiredContentChecklist() throws Exception {
        Long id = products.findBySlugIgnoreCase("bravura-oxford-oxblood").orElseThrow().getId();
        mvc.perform(get("/admin/products/" + id + "/edit"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Required content")))
                .andExpect(content().string(containsString("Preview on storefront")))
                .andExpect(content().string(containsString("data-discount-preview")));
    }

    @Test
    void messageDraftsAndTestSends() throws Exception {
        mvc.perform(post("/admin/messages/drafts").with(csrf()).param("name", "Delay notice")
                        .param("subject", "Order {{order_code}} delayed").param("body", "Hello {{customer_name}}"))
                .andExpect(flash().attribute("success", "Draft saved."));
        Long draft = jdbc.queryForObject("SELECT MAX(id) FROM message_drafts", Long.class);
        mvc.perform(get("/admin/messages").param("draft", draft.toString()))
                .andExpect(content().string(containsString("Delay notice")))
                .andExpect(content().string(containsString("Order {{order_code}} delayed")));
        mvc.perform(post("/admin/messages/test").with(csrf()).param("subject", "Order {{order_code}} delayed").param("body", "Hello {{customer_name}}"))
                .andExpect(flash().attribute("success", containsString("admin@lucabrasiinternational.com")));
        verify(mail).sendPlain("admin@lucabrasiinternational.com", "[TEST] Order LBI-TEST-0001 delayed", "Hello Test Customer");
        mvc.perform(post("/admin/messages/drafts/" + draft + "/delete").with(csrf())).andExpect(flash().attributeExists("success"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM message_drafts WHERE id=?", Integer.class, draft));
    }

    @Test
    void ordersCanBeAcceptedInBulk() throws Exception {
        CustomerOrder a = order(), b = order();
        mvc.perform(post("/admin/orders/bulk-accept").with(csrf()).param("ids", a.getId().toString(), b.getId().toString()))
                .andExpect(flash().attribute("success", "Accepted 2 orders."));
        assertEquals("ACCEPTED", orderRepository.findById(a.getId()).orElseThrow().getAcceptanceStatus());
        assertEquals("ACCEPTED", orderRepository.findById(b.getId()).orElseThrow().getAcceptanceStatus());
        mvc.perform(post("/admin/orders/bulk-accept").with(csrf())).andExpect(flash().attributeExists("error"));
    }

    @Test
    void overviewCanShowAPastDay() throws Exception {
        String day = java.time.LocalDate.now(OrderService.INDIA).minusDays(3).toString();
        mvc.perform(get("/admin").param("day", day)).andExpect(status().isOk()).andExpect(content().string(containsString("Day before")));
    }
}
