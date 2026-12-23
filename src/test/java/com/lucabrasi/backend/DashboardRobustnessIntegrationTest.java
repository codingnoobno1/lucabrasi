package com.lucabrasi.backend;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.customer.CustomerMailService;
import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.domain.DeliveryPartner;
import com.lucabrasi.backend.repository.*;
import com.lucabrasi.backend.service.*;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Cash limits, refunds on rejection, partner editing, payment recheck and the activity record. */
@org.springframework.test.context.TestExecutionListeners(listeners = InventoryFixtureListener.class,
        mergeMode = org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DashboardRobustnessIntegrationTest {
    static final RequestPostProcessor ADMIN = user("admin@lucabrasiinternational.com").roles("ADMIN");

    @Autowired MockMvc mvc;
    @Autowired OrderService orders;
    @Autowired PartnerOperationsService partners;
    @Autowired CustomerOrderRepository orderRepository;
    @Autowired DeliveryPartnerRepository riders;
    @Autowired BrandPartnerRepository brands;
    @Autowired RefundRequestRepository refunds;
    @Autowired PaymentEventRepository events;
    @MockitoBean CustomerMailService mail;
    @MockitoBean RazorpayGatewayService razorpay;

    static String email(String p) {
        return p + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
    }

    CustomerOrder order() {
        var r = orders.createOrder(new StorefrontDtos.CreateOrderRequest(
                "Test Buyer", "buyer@example.test", "9811000000", "1 Test Road", "Yamuna Nagar", "Haryana",
                "135001", "UPI", null, UUID.randomUUID().toString(),
                List.of(new StorefrontDtos.OrderItemRequest("bravura-oxford-oxblood", "9", "Oxblood", 1)), null));
        return orderRepository.findByOrderCodeIgnoreCase(r.orderCode()).orElseThrow();
    }

    CustomerOrder paid(CustomerOrder o) {
        return orders.updateFulfillment(o.getId(), "PAID", "CONFIRMED", null, null, null);
    }

    DeliveryPartner rider(int limit) {
        return partners.saveDeliveryPartner(null, "Limit Rider", email("rider"), "9812000000", "BIKE",
                "Yamuna Nagar", "135", limit, true, "", null);
    }

    CustomerOrder reload(CustomerOrder o) {
        return orderRepository.findById(o.getId()).orElseThrow();
    }

    // ---------- 1. cash limit ----------
    @Test
    void unpaidOrderCannotGoToARiderOverTheCashLimit() throws Exception {
        CustomerOrder o = order();
        DeliveryPartner small = rider((int) o.getTotalRupees() - 1);
        var ex = assertThrows(IllegalArgumentException.class,
                () -> partners.assignPartnersToOrder(o.getId(), null, small.getId(), "admin"));
        assertTrue(ex.getMessage().contains("Cash limit"));
        mvc.perform(get("/admin/dispatch").with(ADMIN).param("orderId", o.getId().toString()).param("status", "ALL"))
                .andExpect(content().string(containsString("Cash limit")));

        paid(o);
        partners.assignPartnersToOrder(o.getId(), null, small.getId(), "admin");
        assertEquals(small.getId(), reload(o).getAssignedDeliveryPartnerId(), "paid orders carry no cash");
    }

    @Test
    void cashAlreadyHeldAndOtherUnpaidStopsCountTowardsTheLimit() {
        CustomerOrder first = order();
        long total = first.getTotalRupees();
        DeliveryPartner r = rider((int) (total * 2 - 1));
        partners.assignPartnersToOrder(first.getId(), null, r.getId(), "admin");
        CustomerOrder second = order();
        assertThrows(IllegalArgumentException.class, () -> partners.assignPartnersToOrder(second.getId(), null, r.getId(), "admin"));

        partners.assignPartnersToOrder(first.getId(), null, null, "admin");
        var stored = riders.findById(r.getId()).orElseThrow();
        stored.setCodCollectedRupees((int) total);
        riders.save(stored);
        assertThrows(IllegalArgumentException.class, () -> partners.assignPartnersToOrder(second.getId(), null, r.getId(), "admin"));
        partners.settleDeliveryPartnerCod(r.getId());
        partners.assignPartnersToOrder(second.getId(), null, r.getId(), "admin");
    }

    // ---------- 2. rejecting paid orders ----------
    @Test
    @org.springframework.security.test.context.support.WithMockUser(username = "admin@lucabrasiinternational.com", roles = "ADMIN")
    void rejectingAPaidOrderCreatesOneRefundRequest() throws Exception {
        CustomerOrder o = paid(order());
        mvc.perform(post("/admin/orders/" + o.getId() + "/reject").with(csrf()).param("reason", "Out of stock"))
                .andExpect(flash().attribute("success", containsString("refund")));
        var list = refunds.findByOrderIdOrderByCreatedAtDesc(o.getId());
        assertEquals(1, list.size());
        assertEquals("APPROVED", list.get(0).getStatus());
        assertEquals(o.getTotalPaise(), list.get(0).getApprovedAmountPaise());
        assertEquals("ORDER_REJECTED", list.get(0).getPolicyCode());

        partners.rejectOrder(o.getId(), "admin", "again");
        assertEquals(1, refunds.findByOrderIdOrderByCreatedAtDesc(o.getId()).size());
        mvc.perform(get("/admin/orders/" + o.getId())).andExpect(content().string(containsString(list.get(0).getRefundCode())));

        CustomerOrder unpaid = order();
        partners.rejectOrder(unpaid.getId(), "admin", "no");
        assertTrue(refunds.findByOrderIdOrderByCreatedAtDesc(unpaid.getId()).isEmpty());
    }

    @Test
    @org.springframework.security.test.context.support.WithMockUser(username = "admin@lucabrasiinternational.com", roles = "ADMIN")
    void rejectingADispatchedOrderShowsAnErrorInsteadOfFailing() throws Exception {
        CustomerOrder o = paid(order());
        orders.updateFulfillment(o.getId(), null, "SHIPPED", null, null, null);
        mvc.perform(post("/admin/orders/" + o.getId() + "/reject").with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists("error"));
    }

    // ---------- 3. editing partners ----------
    @Test
    void editingABrandPartnerKeepsItsStatusAndCanResetItsPassword() throws Exception {
        String e = email("brand");
        var bp = partners.saveBrandPartner(null, "Verma Menswear", "Rohit", e, "9812000111", "Karnal", "", "132001",
                "STARTER_35K", null, 10, "132", null, "", "First#Pass2026");
        partners.updateBrandPartnerStatus(bp.getId(), "SUSPENDED");
        mvc.perform(get("/admin/brand-partners").with(ADMIN).param("edit", bp.getId().toString()))
                .andExpect(content().string(containsString("Edit Verma Menswear")));
        mvc.perform(post("/admin/brand-partners/save").with(ADMIN).with(csrf())
                        .param("id", bp.getId().toString()).param("businessName", "Verma Menswear House")
                        .param("contactName", "Rohit").param("email", e).param("phone", "9812000111")
                        .param("city", "Karnal").param("commissionPercent", "15").param("serviceablePincodes", "132, 133")
                        .param("portalPassword", "Second#Pass2026"))
                .andExpect(flash().attributeExists("success"));
        var saved = brands.findById(bp.getId()).orElseThrow();
        assertEquals("SUSPENDED", saved.getStatus());
        assertEquals(15, saved.getCommissionPercent());
        assertEquals("132, 133", saved.getServiceablePincodes());

        partners.updateBrandPartnerStatus(bp.getId(), "APPROVED");
        mvc.perform(formLogin("/admin/login").user(e).password("Second#Pass2026")).andExpect(redirectedUrl("/brand-partner"));
        mvc.perform(formLogin("/admin/login").user(e).password("First#Pass2026")).andExpect(redirectedUrl("/admin/login?error=true"));
        mvc.perform(get("/admin/brand-partners").with(ADMIN)).andExpect(content().string(containsString("Portal password reset")));
    }

    @Test
    void editingKeepsARiderPausedAndRefusesEmailChanges() throws Exception {
        DeliveryPartner r = rider(10000);
        partners.toggleDeliveryPartner(r.getId());
        mvc.perform(post("/admin/delivery-partners/save").with(ADMIN).with(csrf())
                        .param("id", r.getId().toString()).param("fullName", "Renamed Rider").param("email", r.getEmail())
                        .param("phone", "9812000000").param("hubCity", "Karnal").param("serviceablePincodes", "132")
                        .param("codLimitRupees", "20000"))
                .andExpect(flash().attributeExists("success"));
        var saved = riders.findById(r.getId()).orElseThrow();
        assertFalse(saved.getActive());
        assertEquals("Renamed Rider", saved.getFullName());
        assertEquals(20000, saved.getCodLimitRupees());

        mvc.perform(post("/admin/delivery-partners/save").with(ADMIN).with(csrf())
                        .param("id", r.getId().toString()).param("fullName", "X").param("email", email("other"))
                        .param("phone", "9812000000").param("hubCity", "Karnal").param("serviceablePincodes", "132"))
                .andExpect(flash().attributeExists("error"));
        assertEquals(r.getEmail(), riders.findById(r.getId()).orElseThrow().getEmail());
    }

    // ---------- 4. payment recheck ----------
    @Test
    @org.springframework.security.test.context.support.WithMockUser(username = "admin@lucabrasiinternational.com", roles = "ADMIN")
    void recheckMarksAnOrderPaidOnlyWhenRazorpayConfirmsIt() throws Exception {
        CustomerOrder o = order();
        o.setRazorpayOrderId("order_TEST" + o.getId());
        o.setProviderOrderId("order_TEST" + o.getId());
        orderRepository.save(o);
        when(razorpay.isConfigured()).thenReturn(true);

        when(razorpay.findCapturedPayment(anyString(), anyLong())).thenReturn(Optional.empty());
        mvc.perform(post("/admin/orders/" + o.getId() + "/payment/recheck").with(csrf()))
                .andExpect(flash().attribute("success", containsString("no captured payment")));
        assertEquals("PENDING", reload(o).getPaymentStatus());

        when(razorpay.findCapturedPayment("order_TEST" + o.getId(), o.getTotalPaise())).thenReturn(Optional.of("pay_RECHECK1"));
        mvc.perform(post("/admin/orders/" + o.getId() + "/payment/recheck").with(csrf()))
                .andExpect(flash().attribute("success", containsString("now PAID")));
        assertEquals("PAID", reload(o).getPaymentStatus());
        assertEquals("pay_RECHECK1", reload(o).getProviderPaymentId());
        assertTrue(events.existsByProviderEventId("recheck:pay_RECHECK1"));
        mvc.perform(get("/admin/orders/" + o.getId()))
                .andExpect(content().string(containsString("staff recheck")))
                .andExpect(content().string(containsString("Payment rechecked")));
    }

    @Test
    @org.springframework.security.test.context.support.WithMockUser(username = "admin@lucabrasiinternational.com", roles = "ADMIN")
    void providerErrorsAreShownNotThrown() throws Exception {
        CustomerOrder o = order();
        when(razorpay.findCapturedPayment(any(), anyLong())).thenThrow(new IllegalStateException("Could not reach Razorpay. Try again later."));
        mvc.perform(post("/admin/orders/" + o.getId() + "/payment/recheck").with(csrf()))
                .andExpect(flash().attribute("error", containsString("Razorpay")));
    }

    // ---------- 5. activity record ----------
    @Test
    @org.springframework.security.test.context.support.WithMockUser(username = "ops@example.test", roles = "OPERATIONS")
    void orderPageShowsWhoChangedWhat() throws Exception {
        CustomerOrder o = paid(order());
        DeliveryPartner r = rider(50000);
        partners.acceptOrder(o.getId(), "ops@example.test");
        partners.assignPartnersToOrder(o.getId(), null, r.getId(), "ops@example.test");
        String code = reload(o).getDeliveryOtp();
        mvc.perform(get("/admin/orders/" + o.getId()))
                .andExpect(content().string(containsString("Assigned")))
                .andExpect(content().string(containsString("Fulfillment updated")))
                .andExpect(content().string(containsString("ops@example.test")));
        var details = String.join("|", jdbcDetails(reload(o).getOrderCode()));
        assertFalse(details.contains(code), "delivery codes must never be logged");
    }

    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    List<String> jdbcDetails(String orderCode) {
        return jdbc.queryForList("SELECT COALESCE(detail,'') FROM admin_activity WHERE entity_ref=?", String.class, orderCode);
    }
}
