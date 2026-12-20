package com.lucabrasi.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucabrasi.backend.repository.CustomerOrderRepository;
import com.lucabrasi.backend.service.PartnerOperationsService;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.TestExecutionListeners(listeners=com.lucabrasi.backend.InventoryFixtureListener.class,mergeMode=org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AdminUiWorkspaceIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired CustomerOrderRepository orders;
    @Autowired PartnerOperationsService partners;

    @Test
    @WithMockUser(roles = "ADMIN")
    void workspacesRenderAndFiltersPreserveActualRecords() throws Exception {
        String response = mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content("""
                {"customerName":"UI Preview Customer","customerEmail":"preview@example.test",
                 "customerPhone":"9876543210","shippingAddress":"Sample address",
                 "city":"Yamuna Nagar","state":"Haryana","pincode":"135001","paymentMethod":"UPI",
                 "items":[{"productSlug":"bravura-oxford-oxblood","size":"9","colour":"Oxblood","quantity":1}]}
                """)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String orderCode = json.readTree(response).path("orderCode").asText();
        var order = orders.findByOrderCodeIgnoreCase(orderCode).orElseThrow();
        var brand = partners.saveBrandPartner(null, "Preview partner", "Preview owner",
                "preview-partner@example.test", "9876543210", "Yamuna Nagar", "Haryana", "135001",
                "STARTER_35K", null, 10, "135001", "APPROVED", "UI fixture", null);
        var rider = partners.saveDeliveryPartner(null, "Preview rider", "preview-rider@example.test",
                "9876543210", "BIKE", "Yamuna Nagar", "135001", 10000, true, "UI fixture", null);
        partners.assignPartnersToOrder(order.getId(), brand.getId(), rider.getId(), "test-admin");

        mvc.perform(post("/admin/orders/{id}/update", order.getId())
                        .with(user("ops@example.test").roles("OPERATIONS")).with(csrf())
                        .param("fulfillmentStatus", "QUALITY_CHECKED").param("paymentStatus", "PAID"))
                .andExpect(status().is3xxRedirection());
        assertEquals("PENDING", orders.findById(order.getId()).orElseThrow().getPaymentStatus(),
                "Courier updates must not change the recorded payment state");
        mvc.perform(post("/admin/orders/{id}/update", order.getId()).param("fulfillmentStatus", "PACKED"))
                .andExpect(status().isForbidden());

        mvc.perform(get("/admin/orders").param("q", "UI Preview Customer"))
                .andExpect(status().isOk()).andExpect(content().string(containsString(orderCode)));
        mvc.perform(get("/admin/orders").param("q", "no-such-customer-unique"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("No matching orders")));
        mvc.perform(get("/admin/reviews").param("q", "no-such-review-unique"))
                .andExpect(status().isOk()).andExpect(model().attribute("reviews", empty()));
        mvc.perform(get("/admin/reviews").param("q", "ALL-DAY").param("visibility", "PUBLISHED"))
                .andExpect(status().isOk()).andExpect(model().attribute("reviews", hasSize(1)));
        mvc.perform(get("/admin/orders").param("q", "UI Preview Customer").param("payment", "PAID"))
                .andExpect(status().isOk()).andExpect(model().attribute("orders", empty()));
        mvc.perform(get("/admin/coverage").param("pin", "135001"))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Preview rider")));
        mvc.perform(get("/admin/dispatch").param("orderId", order.getId().toString()))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Save assignment")));
        for (String path : new String[]{"/admin/dispatch", "/admin/coverage", "/admin/customers", "/admin/messages", "/admin/payments"}) {
            mvc.perform(get(path).with(user("catalog@example.test").roles("CATALOG_EDITOR")))
                    .andExpect(status().isForbidden());
            mvc.perform(get(path).with(user("ops@example.test").roles("OPERATIONS")))
                    .andExpect(status().isOk());
            mvc.perform(get(path).with(user("rider@example.test").roles("DELIVERY_PARTNER")))
                    .andExpect(status().isForbidden());
            mvc.perform(get(path).with(anonymous())).andExpect(status().is3xxRedirection());
        }

        // Every redesigned screen renders in normal CI; optional exports use test data only.
        {
            String[] pages = {"/admin", "/admin/orders", "/admin/reviews", "/admin/brand-partners",
                    "/admin/delivery-partners", "/admin/coverage", "/admin/customers", "/admin/messages",
                    "/admin/payments", "/admin/products", "/admin/products/1/edit", "/admin/products/new", "/admin/pricing", "/admin/login",
                    "/admin/refunds", "/admin/coupons", "/admin/enquiries", "/admin/collabs", "/admin/settings",
                    "/admin/orders/" + order.getId(), "/brand-partner", "/delivery-partner"};
            for (String page : pages) export(page, mvc.perform(get(page)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
            export("/admin/dispatch", mvc.perform(get("/admin/dispatch").param("status", "ALL")
                    .param("orderId", order.getId().toString())).andExpect(status().isOk()).andReturn()
                    .getResponse().getContentAsString(StandardCharsets.UTF_8));
            export("/admin/coverage", mvc.perform(get("/admin/coverage").param("pin", "135001"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
            export("/brand-partner", mvc.perform(get("/brand-partner")
                    .with(user(brand.getEmail()).roles("BRAND_PARTNER")))
                    .andExpect(status().isOk()).andExpect(model().attribute("isAdminPreview", false))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
            export("/delivery-partner", mvc.perform(get("/delivery-partner")
                    .with(user(rider.getEmail()).roles("DELIVERY_PARTNER")))
                    .andExpect(status().isOk()).andExpect(model().attribute("isAdminPreview", false))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
            for (String file : new String[]{"admin.css", "admin.js", "luca-brasi-monogram.svg"}) {
                copyResource("static/admin/" + file, "admin/" + file);
            }
            for (String file : new String[]{"oxford-shoes.jpg", "navy-blazer.jpg", "ivory-shirt.jpg", "charcoal-vest.jpg", "black-innerwear.jpg"}) {
                copyResource("static/seed-media/" + file, "media/seed/" + file);
            }
        }
    }

    private void export(String route, String html) throws Exception {
        if (!Boolean.getBoolean("ui.preview.export")) return;
        Path file = Path.of("target/ui-preview" + route + "/index.html");
        Files.createDirectories(file.getParent());
        Files.writeString(file, html, StandardCharsets.UTF_8);
    }

    private void copyResource(String resource, String destination) throws Exception {
        if (!Boolean.getBoolean("ui.preview.export")) return;
        Path target = Path.of("target/ui-preview", destination);
        Files.createDirectories(target.getParent());
        try (var stream = getClass().getClassLoader().getResourceAsStream(resource)) {
            if (stream == null) throw new IllegalStateException("Missing preview resource " + resource);
            Files.copy(stream, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
