package com.lucabrasi.backend;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.customer.CustomerMailService;
import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.repository.*;
import com.lucabrasi.backend.service.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@org.springframework.test.context.TestExecutionListeners(listeners=com.lucabrasi.backend.InventoryFixtureListener.class,mergeMode=org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReviewRegressionTest {

    @Autowired
    OrderService orders;

    @Autowired
    PartnerOperationsService partners;

    @Autowired
    ProductRepository products;

    @Autowired
    CustomerOrderRepository orderRepository;

    @Autowired
    MockMvc mvc;

    @MockitoBean
    CustomerMailService mail;

    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired com.lucabrasi.backend.inventory.InventoryService inventory;
    final String slug = "bravura-oxford-oxblood";

    void stock(int value) {InventoryFixtureListener.stock(jdbc,slug,value);}
    int stock() {return jdbc.queryForObject("SELECT stock_quantity FROM products WHERE slug=?",Integer.class,slug);}
    void expire(CustomerOrder order) {
        jdbc.update("UPDATE customer_orders SET reservation_expires_at=? WHERE id=?",java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(1)),order.getId());
        jdbc.update("UPDATE inventory_reservations SET expires_at=? WHERE order_id=?",java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(1)),order.getId());
        inventory.expire(order.getId());
    }

    CustomerOrder order(int qty) {
        var response = orders.createOrder(
            new StorefrontDtos.CreateOrderRequest(
                "Review Buyer",
                "review@example.test",
                "9876543210",
                "Review test address",
                "Yamuna Nagar",
                "Haryana",
                "135001",
                "UPI",
                null,
                UUID.randomUUID().toString(),
                List.of(
                    new StorefrontDtos.OrderItemRequest(
                        slug,
                        "9",
                        "Oxblood",
                        qty
                    )
                ),
                null
            )
        );
        return orderRepository
            .findByOrderCodeIgnoreCase(response.orderCode())
            .orElseThrow();
    }

    @BeforeEach
    void reset() {
        stock(5);
    }

    @Test
    void cancellingOversoldOrderMustNotCreatePhantomStock() {
        stock(2);var first=order(2);
        assertThrows(IllegalArgumentException.class,()->order(2),"The first checkout owns the last two units");
        assertEquals(0,stock());
        partners.rejectOrder(first.getId(),"admin@example.test","Cancelled before payment");
        partners.rejectOrder(first.getId(),"admin@example.test","Repeated cancel");
        assertEquals(2,stock(),"The hold is released once without creating units");
    }

    @Test
    void reacceptingPaidOrderMustRestoreItsStockDeduction() {
        var order = order(2);
        orders.updateFulfillment(
            order.getId(),
            "PAID",
            "CONFIRMED",
            null,
            null,
            null
        );
        assertEquals(3, stock());
        partners.rejectOrder(
            order.getId(),
            "admin@example.test",
            "Temporary cancellation"
        );
        assertEquals(5, stock());
        partners.acceptOrder(order.getId(), "admin@example.test");
        assertEquals(
            3,
            stock(),
            "An active paid order must consume stock again after cancellation is reversed"
        );
    }

    @Test
    void stockShortfallBlocksDispatchAndCanBeRetriedAfterRestocking() {
        stock(1);var late=order(1);expire(late);
        var winner=order(1);orders.updateFulfillment(winner.getId(),"PAID","CONFIRMED",null,null,null);
        orders.updateFulfillment(late.getId(),"PAID","CONFIRMED",null,null,null);
        assertTrue(orders.getOrder(late.getId()).hasStockShortage());
        assertThrows(IllegalArgumentException.class,()->orders.updateFulfillment(late.getId(),null,"PACKED",null,null,null));
        stock(1);assertFalse(orders.retryStock(late.getId()).hasStockShortage());
        assertEquals(0,stock());orders.updateFulfillment(late.getId(),null,"PACKED",null,null,null);assertEquals(0,stock());
    }

    @Test
    void dispatchedOrderCannotBeCancelledIntoSellableStock() {
        var order = order(1);
        orders.updateFulfillment(
            order.getId(),
            "PAID",
            "SHIPPED",
            null,
            null,
            null
        );
        assertThrows(IllegalArgumentException.class, () ->
            partners.rejectOrder(order.getId(), "admin", "Cancel")
        );
        assertThrows(IllegalArgumentException.class, () ->
            orders.updateFulfillment(
                order.getId(),
                null,
                "CANCELLED",
                null,
                null,
                null
            )
        );
        assertEquals(4, stock());
    }

    @Test
    void pausedRiderSessionMustNotUpdateAnOrder() throws Exception {
        var email = "review-" + UUID.randomUUID() + "@example.test";
        var rider = partners.saveDeliveryPartner(
            null,
            "Review Rider",
            email,
            "9876543210",
            "BIKE",
            "Yamuna Nagar",
            "135",
            10000,
            true,
            "",
            "ReviewPassword2026!"
        );
        var order = order(1);
        partners.assignPartnersToOrder(
            order.getId(),
            null,
            rider.getId(),
            "admin@example.test"
        );
        var login = mvc
            .perform(
                formLogin("/admin/login")
                    .user(email)
                    .password("ReviewPassword2026!")
            )
            .andReturn();
        assertEquals(
            "/delivery-partner",
            login.getResponse().getRedirectedUrl()
        );
        var session = (MockHttpSession) login.getRequest().getSession(false);
        assertNotNull(session);
        partners.toggleDeliveryPartner(rider.getId());
        mvc.perform(
            post("/delivery-partner/orders/" + order.getId() + "/action")
                .session(session)
                .with(csrf())
                .param("action", "OUT_FOR_DELIVERY")
        );
        assertEquals(
            "CONFIRMED",
            orderRepository
                .findById(order.getId())
                .orElseThrow()
                .getFulfillmentStatus(),
            "Pausing a rider must stop already authenticated sessions from changing orders"
        );
    }
}
