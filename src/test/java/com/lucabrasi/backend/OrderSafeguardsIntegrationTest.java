package com.lucabrasi.backend;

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
import com.lucabrasi.backend.service.*;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Stock, cash collection, delivery codes and closed-order protection. */
@org.springframework.test.context.TestExecutionListeners(listeners=com.lucabrasi.backend.InventoryFixtureListener.class,mergeMode=org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrderSafeguardsIntegrationTest {
    private static final String SLUG = "bravura-oxford-oxblood";

    @Autowired MockMvc mockMvc;
    @Autowired OrderService orders;
    @Autowired PartnerOperationsService partners;
    @Autowired CustomerOrderRepository orderRepository;
    @Autowired ProductRepository productRepository;
    @Autowired DeliveryPartnerRepository riderRepository;
    @MockitoBean CustomerMailService mail;

    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    DeliveryPartner rider;

    @BeforeEach
    void createRider() {
        String email = "rider-" + UUID.randomUUID() + "@example.test";
        rider = partners.saveDeliveryPartner(null, "Test Rider", email, "9812000000", "BIKE",
                "Yamuna Nagar", "135", 25000, true, "", null);
    }

    int stock() {
        return productRepository.findBySlugIgnoreCase(SLUG).orElseThrow().getStockQuantity();
    }

    CustomerOrder order(int quantity) {
        var response = orders.createOrder(new StorefrontDtos.CreateOrderRequest(
                "Test Buyer", "buyer@example.test", "9811000000", "1 Test Road", "Yamuna Nagar", "Haryana",
                "135001", "UPI", null, UUID.randomUUID().toString(),
                List.of(new StorefrontDtos.OrderItemRequest(SLUG, "9", "Oxblood", quantity)), null));
        return orderRepository.findByOrderCodeIgnoreCase(response.orderCode()).orElseThrow();
    }

    CustomerOrder assigned() {
        CustomerOrder o = order(1);
        return partners.assignPartnersToOrder(o.getId(), null, rider.getId(), "admin@example.test");
    }

    CustomerOrder deliver(CustomerOrder o, String code, Integer cash) {
        return partners.deliveryPartnerOrderAction(o.getId(), rider.getEmail(), false, "DELIVERED", code, "", cash);
    }

    CustomerOrder reload(CustomerOrder o) {
        return orderRepository.findById(o.getId()).orElseThrow();
    }

    static String wrong(String code) {
        return code.equals("000000") ? "111111" : "000000";
    }

    @Test
    void stockLeavesOnceWhenPackedAndReturnsOnCancel() {
        int before = stock();
        CustomerOrder o = order(2);
        assertEquals(before-2, stock(), "checkout reserves the two units before payment");

        orders.updateFulfillment(o.getId(), "PAID", "CONFIRMED", null, null, null);
        orders.updateFulfillment(o.getId(), null, "PACKED", null, null, null);
        orders.updateFulfillment(o.getId(), null, "PACKED", null, null, null);
        assertEquals(before - 2, stock());

        partners.rejectOrder(o.getId(), "admin@example.test", "test");
        partners.rejectOrder(o.getId(), "admin@example.test", "again");
        assertEquals(before, stock());
    }

    @Test
    void checkoutCannotAskForMoreThanIsInStock() {
        var product = productRepository.findBySlugIgnoreCase(SLUG).orElseThrow();
        int before = product.getStockQuantity();
        InventoryFixtureListener.stock(jdbc,SLUG,1);
        try {
            assertThrows(IllegalArgumentException.class, () -> order(2));
        } finally {
            InventoryFixtureListener.stock(jdbc,SLUG,before);
        }
    }

    @Test
    void shortCashLeavesOrderUnpaidAndFullCashPaysIt() {
        CustomerOrder shortPaid = assigned();
        deliver(shortPaid, shortPaid.getDeliveryOtp(), 1);
        assertEquals("PENDING", reload(shortPaid).getPaymentStatus());

        CustomerOrder full = assigned();
        deliver(full, full.getDeliveryOtp(), (int) full.getTotalRupees());
        assertEquals("PAID", reload(full).getPaymentStatus());
    }

    @Test
    void fiveWrongCodesLockDeliveryUntilReissued() {
        CustomerOrder o = assigned();
        String code = o.getDeliveryOtp();
        for (int i = 0; i < 5; i++) {
            assertThrows(InvalidDeliveryCodeException.class, () -> deliver(o, wrong(code), 0));
        }
        assertEquals(5, reload(o).getDeliveryOtpAttempts(), "failed attempts must survive the exception");
        assertThrows(InvalidDeliveryCodeException.class, () -> deliver(o, code, 0));

        CustomerOrder renewed = partners.reissueDeliveryCode(o.getId());
        deliver(o, renewed.getDeliveryOtp(), 0);
        assertEquals("DELIVERED", reload(o).getDeliveryStatus());
    }

    @Test
    void deliveredOrderCannotBeDeliveredOrReassignedAgain() {
        int before = stock();
        CustomerOrder o = assigned();
        int cash = (int) o.getTotalRupees();
        deliver(o, o.getDeliveryOtp(), cash);
        assertThrows(IllegalArgumentException.class, () -> deliver(o, o.getDeliveryOtp(), cash));
        assertThrows(IllegalArgumentException.class,
                () -> partners.assignPartnersToOrder(o.getId(), null, rider.getId(), "admin@example.test"));
        var saved = riderRepository.findById(rider.getId()).orElseThrow();
        assertEquals(1, saved.getDeliveriesCompleted());
        assertEquals(cash, saved.getCodCollectedRupees());
        assertEquals(before - 1, stock());
    }

    @Test
    @WithMockUser(username = "admin@example.test", roles = "ADMIN")
    void assigningARiderEmailsTheCodeToTheCustomer() throws Exception {
        when(mail.sendDeliveryCode(anyString(), anyString(), anyString())).thenReturn(true);
        CustomerOrder o = order(1);
        mockMvc.perform(post("/admin/orders/" + o.getId() + "/assign").with(csrf())
                        .param("deliveryPartnerId", String.valueOf(rider.getId())))
                .andExpect(status().is3xxRedirection());
        verify(mail).sendDeliveryCode("buyer@example.test", o.getOrderCode(), reload(o).getDeliveryOtp());
        mockMvc.perform(get("/admin/orders/" + o.getId())).andExpect(status().isOk());
        mockMvc.perform(post("/admin/orders/" + o.getId() + "/delivery-code").with(csrf()))
                .andExpect(status().is3xxRedirection());
        verify(mail, times(2)).sendDeliveryCode(anyString(), anyString(), anyString());
    }
}
