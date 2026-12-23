package com.lucabrasi.backend;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.customer.CustomerMailService;
import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.repository.CustomerOrderRepository;
import com.lucabrasi.backend.service.OrderService;
import com.lucabrasi.backend.service.PartnerOperationsService;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Orders, Payments, Overview, Customers and PIN coverage features added from the mockups. */
@org.springframework.test.context.TestExecutionListeners(listeners = InventoryFixtureListener.class,
        mergeMode = org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "ops@example.test", roles = "OPERATIONS")
class ScreenCompletionIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired OrderService orders;
    @Autowired PartnerOperationsService partners;
    @Autowired CustomerOrderRepository orderRepository;
    @MockitoBean CustomerMailService mail;

    CustomerOrder order(String email, String pin) {
        var r = orders.createOrder(new StorefrontDtos.CreateOrderRequest("Karan Sethi", email, "9811000000", "1 Test Road",
                "Yamuna Nagar", "Haryana", pin, "UPI", null, UUID.randomUUID().toString(),
                List.of(new StorefrontDtos.OrderItemRequest("bravura-oxford-oxblood", "9", "Oxblood", 1)), null));
        return orderRepository.findByOrderCodeIgnoreCase(r.orderCode()).orElseThrow();
    }

    @Test
    void ordersHaveQueueCountsAndDateAndRiderFilters() throws Exception {
        CustomerOrder o = order("filters@example.test", "135001");
        var rider = partners.saveDeliveryPartner(null, "Filter Rider", "fr-" + UUID.randomUUID().toString().substring(0, 6) + "@example.test",
                "9812000000", "BIKE", "Yamuna Nagar", "135", 50000, true, "", null);
        partners.assignPartnersToOrder(o.getId(), null, rider.getId(), "ops");
        mvc.perform(get("/admin/orders").param("rider", rider.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(o.getOrderCode())))
                .andExpect(content().string(containsString("Exceptions")))
                .andExpect(content().string(containsString("1 matching orders")));
        String tomorrow = LocalDate.now(OrderService.INDIA).plusDays(1).toString();
        mvc.perform(get("/admin/orders").param("from", tomorrow))
                .andExpect(content().string(containsString("0 matching orders")));
        orders.updateFulfillment(o.getId(), "FAILED", null, null, null, null);
        mvc.perform(get("/admin/orders").param("status", "EXCEPTIONS"))
                .andExpect(content().string(containsString(o.getOrderCode())));
    }

    @Test
    void paymentsShowSummaryReceivedAmountsAndShortCash() throws Exception {
        CustomerOrder o = order("pay@example.test", "135001");
        var rider = partners.saveDeliveryPartner(null, "Cash Rider", "cr-" + UUID.randomUUID().toString().substring(0, 6) + "@example.test",
                "9812000000", "BIKE", "Yamuna Nagar", "135", 50000, true, "", null);
        CustomerOrder assigned = partners.assignPartnersToOrder(o.getId(), null, rider.getId(), "ops");
        partners.deliveryPartnerOrderAction(o.getId(), rider.getEmail(), false, "DELIVERED", assigned.getDeliveryOtp(), null, 100);
        mvc.perform(get("/admin/payments"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Cash held by riders")))
                .andExpect(content().string(containsString("Short ₹" + (o.getTotalRupees() - 100))))
                .andExpect(content().string(containsString("paid short")));
        mvc.perform(get("/admin/payments").param("period", "all")).andExpect(status().isOk());
    }

    @Test
    void overviewShowsTodayDeliverySuccessAndActivity() throws Exception {
        order("overview@example.test", "135001");
        mvc.perform(get("/admin"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Orders today")))
                .andExpect(content().string(containsString("Delivery success")))
                .andExpect(content().string(containsString("Activity")));
    }

    @Test
    void customersGetOneProfileWithOrdersNotesAndFollowUps() throws Exception {
        String email = "repeat-" + UUID.randomUUID().toString().substring(0, 6) + "@example.test";
        CustomerOrder first = order(email, "135001");
        CustomerOrder second = order(email.toUpperCase(), "135001");
        mvc.perform(get("/admin/customers").param("q", email))
                .andExpect(content().string(containsString("Open profile")))
                .andExpect(content().string(containsString(">2<")));
        mvc.perform(get("/admin/customers/profile").param("email", email))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(first.getOrderCode())))
                .andExpect(content().string(containsString(second.getOrderCode())));
        mvc.perform(post("/admin/customers/notes").with(csrf()).param("email", email)
                        .param("note", "Wants size 10 when back").param("followUpOn", LocalDate.now(OrderService.INDIA).toString()))
                .andExpect(flash().attributeExists("success"));
        mvc.perform(get("/admin/customers")).andExpect(content().string(containsString("Wants size 10 when back")));
        mvc.perform(post("/admin/customers/notes").with(csrf()).param("email", email).param("note", ""))
                .andExpect(flash().attributeExists("error"));
        mvc.perform(get("/admin/customers/profile").param("email", "nobody@example.test"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void pausedPinIsNotServiceableAndCheckoutRefusesIt() throws Exception {
        mvc.perform(post("/admin/coverage/pin").with(csrf()).param("pincode", "135002").param("paused", "true").param("note", "Road closed"))
                .andExpect(flash().attributeExists("success"));
        mvc.perform(get("/api/v1/serviceability").param("pincode", "135002"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.serviceable").value(false))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.estimatedDeliveryMessage", containsString("Road closed")));
        assertThrows(IllegalArgumentException.class, () -> order("paused@example.test", "135002"));
        mvc.perform(get("/admin/coverage")).andExpect(content().string(containsString("135002")));
        mvc.perform(post("/admin/coverage/pin").with(csrf()).param("pincode", "135002").param("paused", "false"))
                .andExpect(flash().attributeExists("success"));
        order("resumed@example.test", "135002");
    }
}
