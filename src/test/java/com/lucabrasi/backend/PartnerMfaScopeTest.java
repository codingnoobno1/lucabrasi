package com.lucabrasi.backend;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import com.lucabrasi.backend.service.PartnerOperationsService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@org.springframework.test.context.TestExecutionListeners(listeners=com.lucabrasi.backend.InventoryFixtureListener.class,mergeMode=org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest(
    properties = {
        "app.admin.totp-secret=JBSWY3DPEHPK3PXP",
        "app.admin.login-max-attempts=1000",
    }
)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PartnerMfaScopeTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    PartnerOperationsService partners;

    @Test
    void staffMfaDoesNotRequirePartnersToKnowTheStaffSecret() throws Exception {
        String email = "mfa-" + UUID.randomUUID() + "@example.test";
        partners.saveDeliveryPartner(
            null,
            "MFA Test Rider",
            email,
            "9811000000",
            "BIKE",
            "Yamuna Nagar",
            "135*",
            10000,
            true,
            "",
            "PartnerTestPassword2026!"
        );
        mvc.perform(
            formLogin("/admin/login")
                .user(email)
                .password("PartnerTestPassword2026!")
        ).andExpect(redirectedUrl("/delivery-partner"));
        mvc.perform(
            formLogin("/admin/login")
                .user("admin@lucabrasiinternational.com")
                .password("TestAdminPassword123!")
        ).andExpect(redirectedUrl("/admin/login?mfa=true"));
    }
}
