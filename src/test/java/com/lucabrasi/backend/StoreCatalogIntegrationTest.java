package com.lucabrasi.backend;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.customer.CustomerMailService;
import com.lucabrasi.backend.domain.*;
import com.lucabrasi.backend.repository.*;
import com.lucabrasi.backend.service.*;
import com.lucabrasi.backend.store.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@org.springframework.test.context.TestExecutionListeners(listeners=com.lucabrasi.backend.InventoryFixtureListener.class,mergeMode=org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class StoreCatalogIntegrationTest {

    @Autowired
    StoreCatalogService stores;

    @Autowired
    StoreRepository storeRepo;

    @Autowired
    StoreListingRepository listings;

    @Autowired
    BrandPartnerRepository partners;

    @Autowired
    ProductRepository products;

    @Autowired
    CustomerOrderRepository orders;

    @Autowired
    OrderService orderService;

    @Autowired
    MockMvc mvc;

    @MockitoBean
    CustomerMailService mail;

    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @BeforeEach void stock() {InventoryFixtureListener.stock(jdbc,"bravura-oxford-oxblood",25);}

    BrandPartner partner() {
        var p = new BrandPartner();
        p.setPartnerCode("BP-" + UUID.randomUUID().toString().substring(0, 8));
        p.setBusinessName("Audit Store Owner");
        p.setContactName("Owner");
        p.setEmail(UUID.randomUUID() + "@example.test");
        p.setPhone("9811000000");
        p.setCity("Yamuna Nagar");
        return partners.saveAndFlush(p);
    }

    Store store(String deal) {
        return stores.save(
            null,
            partner().getId(),
            "Yamuna Style",
            "yamuna-" + UUID.randomUUID().toString().substring(0, 8),
            "A partner store",
            "ACTIVE",
            deal,
            10,
            "135*",
            "admin"
        );
    }

    Product shoe() {
        return products
            .findBySlugIgnoreCase("bravura-oxford-oxblood")
            .orElseThrow();
    }

    StorefrontDtos.CreateOrderRequest checkout(
        List<StorefrontDtos.OrderItemRequest> lines
    ) {
        return new StorefrontDtos.CreateOrderRequest(
            "Store Buyer",
            "buyer@example.test",
            "9811000000",
            "1 Test Road",
            "Yamuna Nagar",
            "Haryana",
            "135001",
            "UPI",
            null,
            UUID.randomUUID().toString(),
            lines,
            null
        );
    }

    @Test
    void adminScreensRenderAndOnlyMainAdminCanOnboard() throws Exception {
        mvc.perform(get("/admin/stores").with(user("admin").roles("ADMIN")))
            .andExpect(status().isOk())
            .andExpect(
                content().string(
                    org.hamcrest.Matchers.containsString("Stores &amp; deals")
                )
            );
        mvc.perform(
            get("/admin/stores").with(user("ops").roles("OPERATIONS"))
        ).andExpect(status().isForbidden());
        mvc.perform(
            post("/admin/stores/save")
                .with(user("ops").roles("OPERATIONS"))
                .with(csrf())
        ).andExpect(status().isForbidden());
        mvc.perform(
            post("/admin/brand-partners/save")
                .with(user("ops").roles("OPERATIONS"))
                .with(csrf())
        ).andExpect(status().isForbidden());
        mvc.perform(
            get("/admin/stores")
                .param("edit", "1")
                .with(user("admin").roles("ADMIN"))
        ).andExpect(status().isOk());
    }

    @Test
    void combinedStoreTypeAndTextSearchIsIsolatedAndPaged() throws Exception {
        Store s = store("SHARED_CATALOG");
        stores.publish(s.id, shoe().getId(), true);
        mvc.perform(get("/api/v1/catalog/listings").param("store", s.slug))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/v1/stores/" + s.slug))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(s.id));
        mvc.perform(get("/api/v1/stores/" + s.slug + "/categories"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].slug").value("leather-shoes"));
        mvc.perform(
            get("/api/v2/catalog/listings")
                .param("store", s.slug)
                .param("category", "leather-shoes")
                .param("q", "bravura oxblood")
                .param("size", "1")
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.items[0].store.slug").value(s.slug));
        mvc.perform(
            get("/api/v2/catalog/listings")
                .param("store", s.slug)
                .param("category", "shirts")
        ).andExpect(jsonPath("$.total").value(0));
        mvc.perform(
            get("/api/v2/catalog/listings").param("store", "unknown")
        ).andExpect(jsonPath("$.total").value(0));
        mvc.perform(
            get("/api/v1/products").param("store", "unknown")
        ).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(
            get("/api/v2/catalog/listings").param("size", "999")
        ).andExpect(status().isBadRequest());
    }

    @Test
    void dealPolicyRejectsForeignProductsAndOwnProductsStayOutOfLegacyCatalog() throws Exception {
        Store s = store("PARTNER_CATALOG");
        assertThrows(IllegalArgumentException.class, () ->
            stores.publish(s.id, shoe().getId(), true)
        );
        Product own = new Product();
        own.setSkuCode("AUD-" + UUID.randomUUID().toString().substring(0, 8));
        own.setSlug("audit-" + UUID.randomUUID());
        own.setName("Partner Oxford");
        own.setDescription("Partner-owned shoe");
        own.setMrp(500);
        own.setPrice(400);
        own.setSizesJson("[\"9\"]");
        own.setColoursJson("[{\"name\":\"Black\",\"hex\":\"#000000\"}]");
        own = stores.saveProductForStore(
            own,
            shoe().getCategory().getId(),
            s.id
        );
        assertEquals(s.partner.getId(), own.getOwnerPartnerId());
        Product finalOwn = own;
        assertThrows(IllegalArgumentException.class, () ->
            stores.publish(1L, finalOwn.getId(), true)
        );
        mvc.perform(
            get("/api/v2/catalog/listings").param("store", s.slug)
        ).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/v1/products/" + own.getSlug())).andExpect(
            status().isNotFound()
        );
        Store foreign = store("PARTNER_CATALOG");
        assertThrows(IllegalArgumentException.class, () ->
            stores.publish(foreign.id, finalOwn.getId(), true)
        );
    }

    @Test
    void checkoutRejectsMixedStoresAndSnapshotsCommercialTerms() {
        Store s = store("SHARED_CATALOG");
        stores.publish(s.id, shoe().getId(), true);
        var l = listings
            .findByStoreIdAndProductId(s.id, shoe().getId())
            .orElseThrow();
        var a = new StorefrontDtos.OrderItemRequest(
            shoe().getSlug(),
            "9",
            "Oxblood",
            1,
            l.id
        );
        var b = new StorefrontDtos.OrderItemRequest(
            shoe().getSlug(),
            "9",
            "Oxblood",
            1
        );
        assertThrows(IllegalArgumentException.class, () ->
            orderService.createOrder(checkout(List.of(a, b)))
        );
        var request=checkout(List.of(a));
        var response = orderService.createOrder(request);
        assertEquals(response.orderCode(),orderService.createOrder(request).orderCode());
        var differentStore=new StorefrontDtos.CreateOrderRequest(request.customerName(),request.customerEmail(),request.customerPhone(),request.shippingAddress(),request.city(),request.state(),request.pincode(),request.paymentMethod(),request.couponCode(),request.idempotencyKey(),List.of(b),request.paymentProvider());
        assertThrows(IllegalArgumentException.class,()->orderService.createOrder(differentStore));
        var order = orders
            .findByOrderCodeIgnoreCase(response.orderCode())
            .orElseThrow();
        assertEquals(s.id, order.getStoreId());
        assertEquals(1, order.getStoreDealVersion());
        assertEquals(10, order.getCommissionPercent());
        stores.save(
            s.id,
            s.partner.getId(),
            s.name,
            s.slug,
            s.description,
            "ACTIVE",
            s.dealType,
            15,
            "135*",
            "admin"
        );
        assertEquals(1, order.getStoreDealVersion());
        assertEquals(10, order.getCommissionPercent());
    }

    @Test
    void withdrawingPlatformListingAlsoWithdrawsLegacyProductUrls() throws Exception {
        stores.publish(1L, shoe().getId(), false);
        mvc.perform(get("/api/v1/products/" + shoe().getSlug())).andExpect(
            status().isNotFound()
        );
        mvc.perform(
            get("/api/v2/catalog/listings")
                .param("store", "luca-brasi")
                .param("category", "leather-shoes")
        ).andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void coverageAndSuspensionAreEnforcedAtCheckoutAndOnPublicPages() throws Exception {
        Store s = store("SHARED_CATALOG");
        stores.publish(s.id, shoe().getId(), true);
        assertTrue(stores.serves(s, "135001"));
        assertFalse(stores.serves(s, "110001"));
        var l = listings
            .findByStoreIdAndProductId(s.id, shoe().getId())
            .orElseThrow();
        s.deliveryPincodes = "110001";
        storeRepo.saveAndFlush(s);
        assertThrows(IllegalArgumentException.class, () ->
            orderService.createOrder(
                checkout(
                    List.of(
                        new StorefrontDtos.OrderItemRequest(
                            shoe().getSlug(),
                            "9",
                            "Oxblood",
                            1,
                            l.id
                        )
                    )
                )
            )
        );
        s.partner.setStatus("SUSPENDED");
        partners.saveAndFlush(s.partner);
        mvc.perform(get("/api/v2/stores/" + s.slug)).andExpect(
            status().isNotFound()
        );
        mvc.perform(
            get("/api/v2/catalog/listings").param("store", s.slug)
        ).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v2/catalog/listings/" + l.id)).andExpect(
            status().isNotFound()
        );
    }
}
