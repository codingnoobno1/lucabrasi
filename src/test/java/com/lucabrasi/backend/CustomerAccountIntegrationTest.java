package com.lucabrasi.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lucabrasi.backend.customer.CustomerMailService;
import jakarta.servlet.http.Cookie;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.TestExecutionListeners(listeners=com.lucabrasi.backend.InventoryFixtureListener.class,mergeMode=org.springframework.test.context.TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@SpringBootTest(properties={
    "spring.datasource.url=${CUSTOMER_TEST_DB_URL:jdbc:h2:mem:customer_account_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH}",
    "spring.datasource.driver-class-name=${CUSTOMER_TEST_DB_DRIVER:org.h2.Driver}",
    "spring.datasource.password=${CUSTOMER_TEST_DB_PASSWORD:}",
    "spring.jpa.properties.hibernate.dialect=${CUSTOMER_TEST_DIALECT:org.hibernate.dialect.H2Dialect}",
    "app.customer-auth.enabled=true", "app.customer-auth.otp-secret=customer-test-secret-at-least-thirty-two-characters",
    "app.customer-auth.smtp-username=test", "app.customer-auth.smtp-password=test",
    "app.customer-auth.from-address=accounts@example.test", "app.customer-auth.secure-cookie=true"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CustomerAccountIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.lucabrasi.backend.customer.CustomerAccountService accounts;
    @MockitoBean CustomerMailService mail;
    private final ConcurrentHashMap<String,String> codes=new ConcurrentHashMap<>();
    private static final String PASSWORD="Customer test password 123!";
    private java.util.Map<String,String> registration(String name) {
        return java.util.Map.of("fullName",name,"phone","9876543210","password",PASSWORD,"confirmPassword",PASSWORD,
                "address","42 Test Street","city","Yamuna Nagar","state","Haryana","pincode","135001","landmark","Test Library");
    }
    @BeforeEach void setup() {
        jdbc.update("DELETE FROM customer_orders WHERE customer_account_id IS NOT NULL");
        jdbc.update("DELETE FROM customer_sessions");
        jdbc.update("DELETE FROM customer_email_challenges");
        jdbc.update("DELETE FROM customer_accounts");
        jdbc.update("DELETE FROM customer_auth_limits");
        codes.clear();
        doAnswer(invocation->{codes.put(invocation.getArgument(0),invocation.getArgument(1));return null;}).when(mail).sendCode(anyString(),anyString());
    }
    private String send(String email, boolean register) throws Exception {
        var body=new java.util.HashMap<String,Object>();body.put("email",email);body.put("register",register);
        if(register) body.put("registration",registration("Test Customer"));
        var response=mvc.perform(post("/api/v1/customer/code").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(body)))
            .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getContentAsString()).doesNotContain(codes.get(email.toLowerCase()));
        return mapper.readTree(response.getContentAsString()).path("challengeId").asText();
    }
    private Cookie verify(String email,String challenge) throws Exception {
        var response=mvc.perform(post("/api/v1/customer/verify").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(java.util.Map.of("challengeId",challenge,"code",codes.get(email)))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(email))
            .andReturn().getResponse();
        assertThat(response.getHeader("Set-Cookie")).contains("HttpOnly","Secure","SameSite=Lax");
        return response.getCookie("__Host-lbi_customer");
    }
    @Test void accountExistsOnlyAfterVerificationAndSessionIsIsolatedAndRevocable() throws Exception {
        String challenge=send("buyer@example.test",true);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM customer_accounts",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT code_hash FROM customer_email_challenges WHERE id=?",String.class,challenge)).doesNotContain(codes.get("buyer@example.test"));
        assertThat(jdbc.queryForObject("SELECT registration_json FROM customer_email_challenges WHERE id=?",String.class,challenge)).doesNotContain(PASSWORD,"confirmPassword");
        Cookie cookie=verify("buyer@example.test",challenge);
        assertThat(jdbc.queryForObject("SELECT token_hash FROM customer_sessions",String.class)).isNotEqualTo(cookie.getValue());
        mvc.perform(get("/api/v1/customer/me").cookie(cookie)).andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Test Customer"));
        mvc.perform(get("/api/v1/customer/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/customer/me").with(user("admin").roles("ADMIN"))).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin").cookie(cookie)).andExpect(status().is3xxRedirection());
        mvc.perform(post("/api/v1/customer/verify").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(java.util.Map.of("challengeId",challenge,"code",codes.get("buyer@example.test"))))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/customer/logout").cookie(cookie)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/customer/logout").cookie(cookie).with(csrf())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/customer/me").cookie(cookie)).andExpect(status().isUnauthorized());
    }
    @Test void concurrentVerificationConsumesCodeOnce() throws Exception {
        String challenge=send("concurrent@example.test",true);
        String code=codes.get("concurrent@example.test");
        try(var executor=java.util.concurrent.Executors.newFixedThreadPool(4)) {
            var start=new java.util.concurrent.CountDownLatch(1);
            var futures=new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
            for(int i=0;i<4;i++) futures.add(executor.submit(()->{start.await();return accounts.verify(challenge,code,"concurrent-test",null).isPresent();}));
            start.countDown();
            int successes=0;
            for(var future:futures) if(future.get(15,java.util.concurrent.TimeUnit.SECONDS)) successes++;
            assertThat(successes).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM customer_sessions",Integer.class)).isEqualTo(1);
        }
    }
    @Test void incorrectAttemptsPersistExpiryAndResendAreEnforced() throws Exception {
        String challenge=send("attempt@example.test",true), code=codes.get("attempt@example.test");
        String wrong=code.equals("000000")?"111111":"000000";
        for(int i=0;i<5;i++) mvc.perform(post("/api/v1/customer/verify").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(java.util.Map.of("challengeId",challenge,"code",wrong)))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT attempts FROM customer_email_challenges WHERE id=?",Integer.class,challenge)).isEqualTo(5);
        mvc.perform(post("/api/v1/customer/verify").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(java.util.Map.of("challengeId",challenge,"code",code)))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/customer/code").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(java.util.Map.of("email","attempt@example.test","register",true,"registration",registration("Test")))))
            .andExpect(status().isTooManyRequests());
        jdbc.update("UPDATE customer_auth_limits SET last_requested_at=?",Timestamp.from(Instant.now().minusSeconds(61)));
        String replacement=send("attempt@example.test",true);
        jdbc.update("UPDATE customer_email_challenges SET expires_at=? WHERE id=?",Timestamp.from(Instant.now().minusSeconds(1)),replacement);
        mvc.perform(post("/api/v1/customer/verify").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(java.util.Map.of("challengeId",replacement,"code",codes.get("attempt@example.test"))))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM customer_accounts",Integer.class)).isZero();
    }
    @Test void csrfAndValidationAreRequiredAndUnknownLoginDoesNotCreateAccount() throws Exception {
        mvc.perform(post("/api/v1/customer/code").contentType("application/json").content("{\"email\":\"buyer@example.test\",\"register\":true,\"fullName\":\"Test\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/customer/code").with(csrf()).contentType("application/json").content("{\"email\":\"bad\",\"register\":true,\"fullName\":\"Test\"}")).andExpect(status().isBadRequest());
        String challenge=send("unknown@example.test",false);
        mvc.perform(post("/api/v1/customer/verify").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(java.util.Map.of("challengeId",challenge,"code",codes.get("unknown@example.test")))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REGISTRATION_REQUIRED"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM customer_accounts",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT consumed_at IS NULL FROM customer_email_challenges WHERE id=?",Boolean.class,challenge)).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM customer_sessions",Integer.class)).isZero();
        mvc.perform(post("/api/v1/customer/verify").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(java.util.Map.of("challengeId",challenge,"code",codes.get("unknown@example.test"),"registration",registration("New Buyer")))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("New Buyer"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM customer_accounts",Integer.class)).isEqualTo(1);
        mvc.perform(post("/api/v1/customer/verify").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(java.util.Map.of("challengeId",challenge,"code",codes.get("unknown@example.test"),"registration",registration("Replay")))))
            .andExpect(status().isBadRequest());
    }
    @Test void unverifiedUnknownEmailCannotCreateAccountEvenWithName() throws Exception {
        String challenge=send("unverified@example.test",false), code=codes.get("unverified@example.test");
        String wrong=code.equals("000000")?"111111":"000000";
        mvc.perform(post("/api/v1/customer/verify").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(java.util.Map.of("challengeId",challenge,"code",wrong,"registration",registration("Unverified")))))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM customer_accounts",Integer.class)).isZero();
    }
    @Test
    @org.springframework.test.annotation.DirtiesContext(methodMode=org.springframework.test.annotation.DirtiesContext.MethodMode.BEFORE_METHOD)
    void browserCsrfCookieAndHeaderAreValidated() throws Exception {
        var response=mvc.perform(get("/api/v1/customer/csrf")).andExpect(status().isOk()).andReturn().getResponse();
        String token=mapper.readTree(response.getContentAsString()).path("token").asText();
        String header=mapper.readTree(response.getContentAsString()).path("headerName").asText();
        assertThat(response.getCookie("LBI-CUSTOMER-XSRF")).isNotNull();
        mvc.perform(post("/api/v1/customer/code").cookie(response.getCookie("LBI-CUSTOMER-XSRF")).header(header,token)
            .contentType("application/json").content(mapper.writeValueAsString(java.util.Map.of("email","realcsrf@example.test","register",true,"registration",registration("Test")))))
            .andExpect(status().isOk());
    }
    @Test void passwordLoginRequiresEmailVerificationAndReturnsSavedDetailsWithoutCredentials() throws Exception {
        String email="password@example.test",challenge=send(email,true);
        String body=mapper.writeValueAsString(java.util.Map.of("email",email,"password",PASSWORD));
        mvc.perform(post("/api/v1/customer/login").with(csrf()).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        verify(email,challenge);
        assertThat(jdbc.queryForObject("SELECT password_hash FROM customer_accounts WHERE email=?",String.class,email)).startsWith("$2").doesNotContain(PASSWORD);
        assertThat(jdbc.queryForObject("SELECT registration_json FROM customer_email_challenges WHERE id=?",String.class,challenge)).isNull();
        mvc.perform(post("/api/v1/customer/login").contentType("application/json").content(body)).andExpect(status().isForbidden());
        var response=mvc.perform(post("/api/v1/customer/login").with(csrf()).contentType("application/json").content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.phone").value("9876543210"))
            .andExpect(jsonPath("$.address").value("42 Test Street")).andExpect(jsonPath("$.pincode").value("135001"))
            .andExpect(jsonPath("$.landmark").value("Test Library")).andExpect(jsonPath("$.password").doesNotExist())
            .andExpect(jsonPath("$.passwordHash").doesNotExist()).andReturn().getResponse();
        mvc.perform(get("/api/v1/customer/me").cookie(response.getCookie("__Host-lbi_customer")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.city").value("Yamuna Nagar"));
        var wrong=mvc.perform(post("/api/v1/customer/login").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(java.util.Map.of("email",email,"password","incorrect-password"))))
            .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        var unknown=mvc.perform(post("/api/v1/customer/login").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(java.util.Map.of("email","absent@example.test","password","incorrect-password"))))
            .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        assertThat(wrong).isEqualTo(unknown);
    }
    @Test void registrationRejectsInvalidDetailsAndMismatchedPasswordBeforeSending() throws Exception {
        var details=new java.util.HashMap<>(registration("Test Buyer"));details.put("confirmPassword","different-password");
        mvc.perform(post("/api/v1/customer/code").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(java.util.Map.of("email","invalid@example.test","register",true,"registration",details))))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("Passwords do not match."));
        details.put("confirmPassword",PASSWORD);details.put("pincode","000000");
        mvc.perform(post("/api/v1/customer/code").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(java.util.Map.of("email","invalid@example.test","register",true,"registration",details))))
            .andExpect(status().isBadRequest());
        assertThat(codes).isEmpty();assertThat(jdbc.queryForObject("SELECT count(*) FROM customer_accounts",Integer.class)).isZero();
    }
    @Test void passwordLoginIsRateLimitedPerEmail() throws Exception {
        String body=mapper.writeValueAsString(java.util.Map.of("email","limited@example.test","password",PASSWORD));
        for(int i=0;i<20;i++) mvc.perform(post("/api/v1/customer/login").with(csrf()).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/customer/login").with(csrf()).contentType("application/json").content(body)).andExpect(status().isTooManyRequests());
    }
    @Test void orderHistoryUsesAccountOwnershipNotSubmittedEmailAndExpiredSessionsFail() throws Exception {
        Cookie a=verify("a@example.test",send("a@example.test",true));
        jdbc.update("UPDATE customer_auth_limits SET last_requested_at=?",Timestamp.from(Instant.now().minusSeconds(61)));
        Cookie b=verify("b@example.test",send("b@example.test",true));
        JsonNode products=mapper.readTree(mvc.perform(get("/api/v1/products")).andReturn().getResponse().getContentAsString());
        String slug=products.get(0).path("slug").asText();
        String payload=mapper.writeValueAsString(java.util.Map.of(
            "customerName","Test Customer","customerEmail","a@example.test","customerPhone","9876543210",
            "shippingAddress","Test address 42","city","Yamuna Nagar","state","Haryana","pincode","135001",
            "items",java.util.List.of(java.util.Map.of("productSlug",slug,"size",products.get(0).path("sizes").get(0).asText(),"colour",products.get(0).path("colours").get(0).path("name").asText(),"quantity",1))));
        mvc.perform(post("/api/v1/orders").contentType("application/json").content(payload)).andExpect(status().isCreated());
        mvc.perform(post("/api/v1/customer/orders").cookie(a).with(csrf()).contentType("application/json").content(payload)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/customer/orders").cookie(b).with(csrf()).contentType("application/json").content(payload)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/customer/orders").cookie(a)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/v1/customer/orders").cookie(b)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        jdbc.update("UPDATE customer_sessions SET expires_at=?",Timestamp.from(Instant.now().minusSeconds(1)));
        mvc.perform(get("/api/v1/customer/me").cookie(a)).andExpect(status().isUnauthorized());
    }
}
