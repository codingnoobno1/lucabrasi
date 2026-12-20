package com.lucabrasi.backend;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.lucabrasi.backend.repository.AdminUserRepository;
import com.lucabrasi.backend.repository.BrandPartnerRepository;
import com.lucabrasi.backend.repository.DeliveryPartnerRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Onboarding through the admin forms, then signing in with the real login form. */
@org.springframework.test.context.TestExecutionListeners(listeners=com.lucabrasi.backend.InventoryFixtureListener.class,mergeMode=org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PartnerOnboardingIntegrationTest {
    static final String PASSWORD = "Partner#Pass2026";
    static final RequestPostProcessor ADMIN = user("admin@lucabrasiinternational.com").roles("ADMIN");
    static final RequestPostProcessor OPS = user("ops@example.test").roles("OPERATIONS");

    @Autowired MockMvc mvc;
    @Autowired AdminUserRepository users;
    @Autowired BrandPartnerRepository brands;
    @Autowired DeliveryPartnerRepository riders;

    static String email(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test";
    }

    void addBrand(RequestPostProcessor who, String email, String password, String expectFlash) throws Exception {
        mvc.perform(post("/admin/brand-partners/save").with(who).with(csrf())
                        .param("businessName", "Verma Menswear").param("contactName", "Rohit Verma")
                        .param("email", email).param("phone", "9812000111").param("city", "Karnal")
                        .param("pincode", "132001").param("tier", "STARTER_35K").param("commissionPercent", "10")
                        .param("serviceablePincodes", "132").param("portalPassword", password))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists(expectFlash));
    }

    void addRider(RequestPostProcessor who, String email, String password, String expectFlash) throws Exception {
        mvc.perform(post("/admin/delivery-partners/save").with(who).with(csrf())
                        .param("fullName", "Rohit Kumar").param("email", email).param("phone", "9812000222")
                        .param("vehicleType", "BIKE").param("hubCity", "Yamuna Nagar")
                        .param("serviceablePincodes", "135").param("codLimitRupees", "10000")
                        .param("portalPassword", password))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attributeExists(expectFlash));
    }

    @Test
    void brandPartnerSignsInToItsPortalOnlyWhileApproved() throws Exception {
        String email = email("brand");
        addBrand(ADMIN, email, PASSWORD, "success");
        mvc.perform(formLogin("/admin/login").user(email).password(PASSWORD))
                .andExpect(redirectedUrl("/brand-partner"));
        mvc.perform(get("/brand-partner").with(user(email).roles("BRAND_PARTNER"))).andExpect(status().isOk());
        mvc.perform(get("/admin/orders").with(user(email).roles("BRAND_PARTNER"))).andExpect(status().isForbidden());

        Long id = brands.findByEmailIgnoreCase(email).orElseThrow().getId();
        mvc.perform(post("/admin/brand-partners/" + id + "/status").with(ADMIN).with(csrf()).param("status", "SUSPENDED"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(formLogin("/admin/login").user(email).password(PASSWORD))
                .andExpect(redirectedUrl("/admin/login?error=true"));
    }

    @Test
    void riderSignsInOnlyWhileActive() throws Exception {
        String email = email("rider");
        addRider(ADMIN, email, PASSWORD, "success");
        mvc.perform(formLogin("/admin/login").user(email).password(PASSWORD))
                .andExpect(redirectedUrl("/delivery-partner"));
        mvc.perform(get("/delivery-partner").with(user(email).roles("DELIVERY_PARTNER"))).andExpect(status().isOk());

        Long id = riders.findByEmailIgnoreCase(email).orElseThrow().getId();
        mvc.perform(post("/admin/delivery-partners/" + id + "/toggle").with(ADMIN).with(csrf()));
        mvc.perform(formLogin("/admin/login").user(email).password(PASSWORD))
                .andExpect(redirectedUrl("/admin/login?error=true"));
        mvc.perform(post("/admin/delivery-partners/" + id + "/toggle").with(ADMIN).with(csrf()));
        mvc.perform(formLogin("/admin/login").user(email).password(PASSWORD))
                .andExpect(redirectedUrl("/delivery-partner"));
    }

    @Test
    void onboardingCannotTakeOverAStaffAccount() throws Exception {
        addBrand(ADMIN, "admin@lucabrasiinternational.com", PASSWORD, "error");
        var admin = users.findByEmailIgnoreCase("admin@lucabrasiinternational.com").orElseThrow();
        assertEquals("ROLE_ADMIN", admin.getRole());
        assertTrue(admin.getActive());
        assertTrue(brands.findByEmailIgnoreCase("admin@lucabrasiinternational.com").isEmpty());
    }

    @Test
    void onboardingCannotReuseAnotherPartnersLogin() throws Exception {
        String email = email("shared");
        addRider(ADMIN, email, PASSWORD, "success");
        addBrand(ADMIN, email, "Other#Pass2026", "error");
        assertEquals("ROLE_DELIVERY_PARTNER", users.findByEmailIgnoreCase(email).orElseThrow().getRole());
        mvc.perform(formLogin("/admin/login").user(email).password(PASSWORD))
                .andExpect(redirectedUrl("/delivery-partner"));
    }

    @Test
    void duplicatePartnerEmailShowsAClearError() throws Exception {
        String email = email("dup");
        addBrand(ADMIN, email, PASSWORD, "success");
        addBrand(ADMIN, email, PASSWORD, "error");
        assertEquals(1, brands.findAll().stream().filter(b -> b.getEmail().equals(email)).count());
    }

    @Test
    void shortPortalPasswordIsRejectedWithoutCreatingThePartner() throws Exception {
        String email = email("short");
        addRider(ADMIN, email, "short", "error");
        assertTrue(riders.findByEmailIgnoreCase(email).isEmpty(), "partner saved without its login");
    }

    @Test
    void messageStudioRendersForOperations() throws Exception {
        mvc.perform(get("/admin/messages").with(OPS)).andExpect(status().isOk());
    }
}
