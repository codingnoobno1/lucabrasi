package com.lucabrasi.backend;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.customer.CustomerMailService;
import com.lucabrasi.backend.repository.MessageLogRepository;
import com.lucabrasi.backend.service.OrderService;
import com.lucabrasi.backend.service.PartnerOperationsService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@org.springframework.test.context.TestExecutionListeners(listeners=com.lucabrasi.backend.InventoryFixtureListener.class,mergeMode=org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MessageStudioIntegrationTest {
    static final RequestPostProcessor OPS = user("ops@example.test").roles("OPERATIONS");

    @Autowired MockMvc mvc;
    @Autowired OrderService orders;
    @Autowired PartnerOperationsService partners;
    @Autowired MessageLogRepository log;
    @MockitoBean CustomerMailService mail;

    @BeforeEach
    void mailReady() {
        when(mail.isConfigured()).thenReturn(true);
        when(mail.sendPlain(anyString(), anyString(), anyString())).thenReturn(true);
    }

    String orderCode() {
        return orders.createOrder(new StorefrontDtos.CreateOrderRequest(
                "Aarav Sharma", "aarav@example.test", "9811000000", "1 Test Road", "Yamuna Nagar", "Haryana",
                "135001", "UPI", null, UUID.randomUUID().toString(),
                List.of(new StorefrontDtos.OrderItemRequest("bravura-oxford-oxblood", "9", "Oxblood", 1)), null)).orderCode();
    }

    ResultActions send(String recipient, String orderCode, String subject, String body) throws Exception {
        return mvc.perform(post("/admin/messages/send").with(OPS).with(csrf())
                .param("recipient", recipient).param("orderCode", orderCode)
                .param("subject", subject).param("body", body));
    }

    @Test
    void orderEmailGoesToItsCustomerWithPlaceholdersFilled() throws Exception {
        String code = orderCode();
        send("", code, "Order {{order_code}} update", "Hello {{customer_name}}, track: {{tracking_link}}")
                .andExpect(flash().attribute("success", "Email sent to aarav@example.test."));
        verify(mail).sendPlain("aarav@example.test", "Order " + code + " update",
                "Hello Aarav Sharma, track: http://localhost:3000/track-order?orderCode=" + code);
        assertEquals("SENT", log.findTop20ByOrderByCreatedAtDescIdDesc().get(0).getStatus());
        mvc.perform(get("/admin/messages").with(OPS))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Order " + code + " update")));
    }

    @Test
    void partnerOnFileCanBeEmailed() throws Exception {
        String email = "partner-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
        partners.saveDeliveryPartner(null, "Rohit Kumar", email, "9812000000", "BIKE", "Yamuna Nagar", "135",
                10000, true, "", null);
        send(email, "", "Welcome", "Hello {{partner_name}}").andExpect(flash().attributeExists("success"));
        verify(mail).sendPlain(email, "Welcome", "Hello Rohit Kumar");
    }

    @Test
    void addressesNotOnFileAreRefused() throws Exception {
        send("stranger@example.test", "", "Hi", "Hello").andExpect(flash().attributeExists("error"));
        send("stranger@example.test", orderCode(), "Hi", "Hello").andExpect(flash().attributeExists("error"));
        verify(mail, never()).sendPlain(anyString(), anyString(), anyString());
    }

    @Test
    void unfilledPlaceholdersAndBadInputAreRefused() throws Exception {
        String email = "partner-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
        partners.saveDeliveryPartner(null, "Rider", email, "9812000000", "BIKE", "Yamuna Nagar", "135",
                10000, true, "", null);
        send(email, "", "Hi", "Order {{order_code}}").andExpect(flash().attributeExists("error"));
        send(email, "", "", "Hello").andExpect(flash().attributeExists("error"));
        send("", "LBI-NOPE", "Hi", "Hello").andExpect(flash().attributeExists("error"));
        verify(mail, never()).sendPlain(anyString(), anyString(), anyString());
    }

    @Test
    void failedSendIsReportedAndLogged() throws Exception {
        when(mail.sendPlain(anyString(), anyString(), anyString())).thenReturn(false);
        send("", orderCode(), "Hi", "Hello").andExpect(flash().attributeExists("error"));
        assertEquals("FAILED", log.findTop20ByOrderByCreatedAtDescIdDesc().get(0).getStatus());
    }

    @Test
    void sendingIsBlockedWhenMailIsNotSetUp() throws Exception {
        when(mail.isConfigured()).thenReturn(false);
        send("", orderCode(), "Hi", "Hello").andExpect(flash().attributeExists("error"));
        mvc.perform(get("/admin/messages").with(OPS)).andExpect(content().string(containsString("Email not set up")));
        verify(mail, never()).sendPlain(anyString(), anyString(), anyString());
    }

    @Test
    void partnersAndCatalogEditorsCannotSend() throws Exception {
        mvc.perform(post("/admin/messages/send").with(user("p@example.test").roles("BRAND_PARTNER")).with(csrf())
                .param("subject", "Hi").param("body", "Hello")).andExpect(status().isForbidden());
        mvc.perform(post("/admin/messages/send").with(user("c@example.test").roles("CATALOG_EDITOR")).with(csrf())
                .param("subject", "Hi").param("body", "Hello")).andExpect(status().isForbidden());
        mvc.perform(post("/admin/messages/send").with(OPS).param("subject", "Hi").param("body", "Hello"))
                .andExpect(status().isForbidden());
    }
}
