package com.lucabrasi.backend.api;

import com.lucabrasi.backend.customer.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.Map;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/customer")
public class CustomerAccountController {
    private final CustomerAccountService accounts;
    private final CustomerAuthProperties properties;
    private final com.lucabrasi.backend.service.OrderService orders;
    public CustomerAccountController(CustomerAccountService accounts, CustomerAuthProperties properties,
            com.lucabrasi.backend.service.OrderService orders) {
        this.accounts=accounts; this.properties=properties; this.orders=orders;
    }
    public record RequestCode(@NotBlank @Email @Size(max=180) String email,
                              boolean register, @Valid CustomerRegistration registration) {}
    public record VerifyCode(@NotBlank @Pattern(regexp="[a-f0-9-]{36}") String challengeId,
                             @NotBlank @Pattern(regexp="[0-9]{6}") String code,
                             @Valid CustomerRegistration registration) {}
    public record PasswordLogin(@NotBlank @Email @Size(max=180) String email,
                                @NotBlank @Size(max=72) String password) {
        @Override public String toString() {return "PasswordLogin[redacted]";}
    }
    @GetMapping("/config") public Map<String,Object> config() { return Map.of("enabled",accounts.enabled()); }
    @GetMapping("/csrf") public Map<String,String> csrf(CsrfToken csrf) {
        return Map.of("token",csrf.getToken(),"headerName",csrf.getHeaderName());
    }
    @PostMapping("/code") public CustomerAccountService.Challenge send(@Valid @RequestBody RequestCode req,HttpServletRequest request) {
        return accounts.requestCode(req.email(),req.registration(),req.register(),request.getRemoteAddr());
    }
    @PostMapping("/verify") public ResponseEntity<?> verify(@Valid @RequestBody VerifyCode req,HttpServletRequest request) {
        var result=accounts.verify(req.challengeId(),req.code(),request.getRemoteAddr(),CustomerAccountService.tokenFrom(request),req.registration());
        if(result.registrationRequired()) return ResponseEntity.status(409).body(Map.of("code","REGISTRATION_REQUIRED",
                "error","Email verified. Complete the registration form to create your account."));
        if(result.login()==null) return ResponseEntity.badRequest().body(Map.of("error","The code is invalid, expired or no longer usable. Use the newest email, or request a new code."));
        var login=result.login();
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE,cookie(login.token(),CustomerAccountService.SESSION_LIFETIME.toSeconds()).toString()).body(login.profile());
    }
    @PostMapping("/login") public ResponseEntity<?> passwordLogin(@Valid @RequestBody PasswordLogin req,HttpServletRequest request) {
        if(req.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72)
            return ResponseEntity.badRequest().body(Map.of("error","Password must use at most 72 UTF-8 bytes."));
        var result=accounts.passwordLogin(req.email(),req.password(),request.getRemoteAddr(),CustomerAccountService.tokenFrom(request));
        if(result.isEmpty()) return ResponseEntity.status(401).body(Map.of("error","Email or password is incorrect. You can also sign in with an email code."));
        var login=result.orElseThrow();
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE,cookie(login.token(),CustomerAccountService.SESSION_LIFETIME.toSeconds()).toString()).body(login.profile());
    }
    @GetMapping("/me") public CustomerAccountService.Profile me(@AuthenticationPrincipal CustomerAccountService.Profile profile) { return profile; }
    @GetMapping("/orders") public List<CustomerAccountService.AccountOrder> orders(@AuthenticationPrincipal CustomerAccountService.Profile profile,
                                                                                @RequestParam(defaultValue="0") @Min(0) @Max(10000) int page) {
        return accounts.orders(profile.id(),page);
    }
    @PostMapping("/orders") public com.lucabrasi.backend.api.dto.StorefrontDtos.CreateOrderResponse createOrder(
            @AuthenticationPrincipal CustomerAccountService.Profile profile,
            @Valid @RequestBody com.lucabrasi.backend.api.dto.StorefrontDtos.CreateOrderRequest req) {
        if (!profile.email().equals(CustomerAccountService.normalizeEmail(req.customerEmail())))
            throw new IllegalArgumentException("Use your verified account email for this order.");
        return orders.createOrder(req,profile.id());
    }
    @PostMapping("/logout") public ResponseEntity<?> logout(HttpServletRequest request) {
        accounts.revoke(CustomerAccountService.tokenFrom(request));
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE,cookie("",0).toString()).body(Map.of("signedOut",true));
    }
    private ResponseCookie cookie(String token,long maxAge) {
        return ResponseCookie.from(CustomerAccountService.COOKIE,token).httpOnly(true).secure(properties.isSecureCookie())
                .sameSite("Lax").path("/").maxAge(maxAge).build();
    }
}
