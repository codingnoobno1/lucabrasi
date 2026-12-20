package com.lucabrasi.backend;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.customer.CustomerMailService;
import com.lucabrasi.backend.repository.CategoryRepository;
import com.lucabrasi.backend.repository.ProductRepository;
import com.lucabrasi.backend.service.OrderService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** Audit probes only: isolated H2, mocked mail, payment credentials disabled by test profile. */
@org.springframework.test.context.TestExecutionListeners(listeners=com.lucabrasi.backend.InventoryFixtureListener.class,mergeMode=org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CatalogAuditRegressionTest {

    private static final String SLUG = "bravura-oxford-oxblood";

    @Autowired
    MockMvc mvc;

    @Autowired
    ProductRepository products;

    @Autowired
    CategoryRepository categories;

    @Autowired
    OrderService orders;

    @MockitoBean
    CustomerMailService mail;

    @Test
    void inactiveProductMustNotBeAvailableThroughPublicDetail() throws Exception {
        var product = products.findBySlugIgnoreCase(SLUG).orElseThrow();
        product.setActive(false);
        products.saveAndFlush(product);
        mvc.perform(get("/api/v1/products/" + SLUG)).andExpect(
            status().isNotFound()
        );
    }

    @Test
    void inactiveCategoryMustHideItsProductsFromPublicCatalog() throws Exception {
        var category = categories
            .findBySlugIgnoreCase("leather-shoes")
            .orElseThrow();
        category.setActive(false);
        categories.saveAndFlush(category);
        mvc.perform(get("/api/v1/products").param("category", "leather-shoes"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void checkoutMustRejectSizeAndColourNotSoldForProduct() {
        var request = new StorefrontDtos.CreateOrderRequest(
            "Audit Customer",
            "audit@example.test",
            "9811000000",
            "1 Test Road",
            "Yamuna Nagar",
            "Haryana",
            "135001",
            "UPI",
            null,
            UUID.randomUUID().toString(),
            List.of(
                new StorefrontDtos.OrderItemRequest(SLUG, "99", "NotSold", 1)
            ),
            null
        );
        assertThrows(
            IllegalArgumentException.class,
            () -> orders.createOrder(request),
            "An order must refer to an actual sellable size/colour variant"
        );
    }
}
