package com.lucabrasi.backend;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.customer.CustomerMailService;
import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.domain.DeliveryPartner;
import com.lucabrasi.backend.repository.CustomerOrderRepository;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@org.springframework.test.context.TestExecutionListeners(listeners = InventoryFixtureListener.class,
        mergeMode = org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest(properties = "app.notifications.order-emails=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MobileApiIntegrationTest {
    static final String PASSWORD = "Rider#Mobile2026";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired OrderService orders;
    @Autowired PartnerOperationsService partners;
    @Autowired CustomerOrderRepository orderRepository;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @MockitoBean CustomerMailService mail;

    DeliveryPartner rider;

    @BeforeEach
    void setUp() {
        when(mail.isConfigured()).thenReturn(true);
        when(mail.sendPlain(anyString(), anyString(), anyString())).thenReturn(true);
        when(mail.sendDeliveryCode(anyString(), anyString(), anyString())).thenReturn(true);
        rider = partners.saveDeliveryPartner(null, "Mobile Rider", "m-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test",
                "9812000000", "BIKE", "Yamuna Nagar", "135", 50000, true, "", PASSWORD);
    }

    String login(String email, String password) throws Exception {
        String body = mvc.perform(post("/api/mobile/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(java.util.Map.of("email", email, "password", password, "deviceName", "Test phone"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("RIDER"))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).path("token").asText();
    }

    CustomerOrder assignedOrder() {
        var r = orders.createOrder(new StorefrontDtos.CreateOrderRequest("Aarav Sharma", "aarav@example.test", "9811000000",
                "1 Test Road", "Yamuna Nagar", "Haryana", "135001", "UPI", null, UUID.randomUUID().toString(),
                List.of(new StorefrontDtos.OrderItemRequest("bravura-oxford-oxblood", "9", "Oxblood", 1)), null));
        var o = orderRepository.findByOrderCodeIgnoreCase(r.orderCode()).orElseThrow();
        return partners.assignPartnersToOrder(o.getId(), null, rider.getId(), "admin");
    }

    @Test
    void riderSignsInSeesDeliveryAndCompletesItWithTheEmailedCode() throws Exception {
        String token = login(rider.getEmail(), PASSWORD);
        CustomerOrder o = assignedOrder();
        String code = o.getDeliveryOtp();

        String list = mvc.perform(get("/api/mobile/v1/rider/deliveries").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].orderCode").value(o.getOrderCode()))
                .andExpect(jsonPath("$[0].cashToCollectRupees").value((int) o.getTotalRupees()))
                .andExpect(jsonPath("$[0].items[0].size").value("9"))
                .andReturn().getResponse().getContentAsString();
        assertFalse(list.contains(code), "the rider must never receive the delivery code");
        assertFalse(list.contains("aarav@example.test"), "the rider gets no customer email");

        mvc.perform(post("/api/mobile/v1/rider/deliveries/" + o.getId() + "/status").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"action\":\"out_for_delivery\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.deliveryStatus").value("OUT_FOR_DELIVERY"));

        mvc.perform(post("/api/mobile/v1/rider/deliveries/" + o.getId() + "/complete").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + (code.equals("000000") ? "111111" : "000000") + "\",\"cashCollectedRupees\":0}"))
                .andExpect(status().is(422)).andExpect(jsonPath("$.error").value("wrong_delivery_code"));

        mvc.perform(post("/api/mobile/v1/rider/deliveries/" + o.getId() + "/complete").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"cashCollectedRupees\":" + o.getTotalRupees() + ",\"note\":\"Handed over\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveryStatus").value("DELIVERED"))
                .andExpect(jsonPath("$.paymentStatus").value("PAID"));

        mvc.perform(post("/api/mobile/v1/rider/deliveries/" + o.getId() + "/complete").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().is(409));
    }

    @Test
    void ridersOnlySeeTheirOwnDeliveries() throws Exception {
        CustomerOrder o = assignedOrder();
        var other = partners.saveDeliveryPartner(null, "Other", "o-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test",
                "9812000001", "BIKE", "Yamuna Nagar", "135", 50000, true, "", PASSWORD);
        String token = login(other.getEmail(), PASSWORD);
        mvc.perform(get("/api/mobile/v1/rider/deliveries/" + o.getId()).header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/mobile/v1/rider/deliveries/" + o.getId() + "/complete").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"123456\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/mobile/v1/partner/orders").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void tokensStopWorkingOnLogoutPauseOrPasswordReset() throws Exception {
        mvc.perform(get("/api/mobile/v1/me")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("unauthorized"));
        String token = login(rider.getEmail(), PASSWORD);
        mvc.perform(get("/api/mobile/v1/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.cashLimitRupees").value(50000));

        partners.toggleDeliveryPartner(rider.getId());
        mvc.perform(get("/api/mobile/v1/me").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
        partners.toggleDeliveryPartner(rider.getId());
        mvc.perform(get("/api/mobile/v1/me").header("Authorization", "Bearer " + token)).andExpect(status().isOk());

        partners.saveDeliveryPartner(rider.getId(), rider.getFullName(), rider.getEmail(), rider.getPhone(), "BIKE",
                rider.getHubCity(), "135", 50000, null, "", "Changed#Pass2026");
        mvc.perform(get("/api/mobile/v1/me").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());

        String fresh = login(rider.getEmail(), "Changed#Pass2026");
        mvc.perform(post("/api/mobile/v1/auth/logout").header("Authorization", "Bearer " + fresh)).andExpect(status().isNoContent());
        mvc.perform(get("/api/mobile/v1/me").header("Authorization", "Bearer " + fresh)).andExpect(status().isUnauthorized());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_tokens WHERE token_hash LIKE ?", Integer.class, fresh));
    }

    @Test
    void wrongPasswordsAndStaffLoginsAreRefusedAndRateLimited() throws Exception {
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/api/mobile/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + rider.getEmail() + "\",\"password\":\"wrong-password\"}"))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/mobile/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + rider.getEmail() + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().is(429));
        mvc.perform(post("/api/mobile/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@lucabrasiinternational.com\",\"password\":\"ChangeMe@LucaBrasi2026!\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Autowired com.lucabrasi.backend.customer.CustomerAccountService accounts;

    @Test
    void customerSeesTheDeliveryCodeOnlyWhileTheParcelIsOnItsWay() {
        String email = "c-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
        jdbc.update("INSERT INTO customer_accounts(email,full_name,email_verified_at,created_at) VALUES(?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", email, "Aarav");
        long account = jdbc.queryForObject("SELECT id FROM customer_accounts WHERE email=?", Long.class, email);
        CustomerOrder o = assignedOrder();
        jdbc.update("UPDATE customer_orders SET customer_account_id=? WHERE id=?", account, o.getId());
        assertEquals(o.getDeliveryOtp(), accounts.orders(account, 0).get(0).deliveryCode());

        partners.deliveryPartnerOrderAction(o.getId(), rider.getEmail(), false, "DELIVERED", o.getDeliveryOtp(), null, (int) o.getTotalRupees());
        assertNull(accounts.orders(account, 0).get(0).deliveryCode(), "no code once delivered");
    }

    @Test
    void orderEmailsAreSentOnceForOutForDeliveryAndDelivered() throws Exception {
        CustomerOrder o = assignedOrder();
        partners.deliveryPartnerOrderAction(o.getId(), rider.getEmail(), false, "OUT_FOR_DELIVERY", null, null, null);
        partners.deliveryPartnerOrderAction(o.getId(), rider.getEmail(), false, "OUT_FOR_DELIVERY", null, null, null);
        verify(mail, timeout(3000).times(1)).sendPlain(eq("aarav@example.test"), contains("out for delivery"), contains(o.getDeliveryOtp()));
        partners.deliveryPartnerOrderAction(o.getId(), rider.getEmail(), false, "DELIVERED", o.getDeliveryOtp(), null, (int) o.getTotalRupees());
        verify(mail, timeout(3000).times(1)).sendPlain(eq("aarav@example.test"), contains("delivered"), anyString());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM order_emails WHERE order_id=?", Integer.class, o.getId()));
    }
}
