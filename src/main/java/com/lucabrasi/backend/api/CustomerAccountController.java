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
                              @Size(max=150) String fullName, boolean register) {}
    public record VerifyCode(@NotBlank @Pattern(regexp="[a-f0-9-]{36}") String challengeId,
                             @NotBlank @Pattern(regexp="[0-9]{6}") String code) {}
    @GetMapping("/config") public Map<String,Object> config() { return Map.of("enabled",accounts.enabled()); }
    @GetMapping("/csrf") public Map<String,String> csrf(CsrfToken csrf) {
        return Map.of("token",csrf.getToken(),"headerName",csrf.getHeaderName());
    }
    @PostMapping("/code") public CustomerAccountService.Challenge send(@Valid @RequestBody RequestCode req,HttpServletRequest request) {
        return accounts.requestCode(req.email(),req.fullName(),req.register(),request.getRemoteAddr());
    }
    @PostMapping("/verify") public ResponseEntity<?> verify(@Valid @RequestBody VerifyCode req,HttpServletRequest request) {
        var result=accounts.verify(req.challengeId(),req.code(),request.getRemoteAddr(),CustomerAccountService.tokenFrom(request));
        if(result.isEmpty()) return ResponseEntity.badRequest().body(Map.of("error","The code is invalid, expired or no longer usable. Request a new code if needed."));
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
