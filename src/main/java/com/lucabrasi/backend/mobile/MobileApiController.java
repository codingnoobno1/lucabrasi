package com.lucabrasi.backend.mobile;

import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.repository.CustomerOrderRepository;
import com.lucabrasi.backend.service.InvalidDeliveryCodeException;
import com.lucabrasi.backend.service.PartnerOperationsService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * Version 1 of the API for the future rider and partner mobile apps. Sign in returns a bearer token;
 * every other call needs "Authorization: Bearer <token>". Errors come back as {"error","message"}.
 */
@RestController
@RequestMapping("/api/mobile/v1")
public class MobileApiController {
    private static final Set<String> RIDER_STEPS = Set.of("ACCEPT_DELIVERY", "PICKED_UP", "OUT_FOR_DELIVERY", "FAILED_ATTEMPT");
    private static final Set<String> HUB_STEPS = Set.of("ACCEPT_HUB", "MARK_PACKED");

    private final MobileTokenService tokens;
    private final PartnerOperationsService partners;
    private final CustomerOrderRepository orders;

    public MobileApiController(MobileTokenService tokens, PartnerOperationsService partners, CustomerOrderRepository orders) {
        this.tokens = tokens;
        this.partners = partners;
        this.orders = orders;
    }

    // ---------- sign-in ----------
    @PostMapping("/auth/login")
    public MobileDtos.LoginResponse login(@Valid @RequestBody MobileDtos.LoginRequest req) {
        var s = tokens.login(req.email(), req.password(), req.deviceName());
        return new MobileDtos.LoginResponse(s.token(), s.expiresAt(), role(s.role()), s.name(), s.email());
    }

    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(@RequestHeader(value = "Authorization", required = false) String header) {
        if (header != null && header.startsWith("Bearer ")) tokens.revoke(header.substring(7).trim());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public MobileDtos.Me me(Authentication auth) {
        if (isRider(auth)) {
            var r = rider(auth);
            return new MobileDtos.Me(r.getEmail(), "RIDER", r.getFullName(), r.getPartnerCode(), r.getHubCity(),
                    r.getServiceablePincodes(), r.getCodCollectedRupees(), r.getCodLimitRupees(), null, r.getDeliveriesCompleted());
        }
        var b = partners.findBrandPartnerByEmail(auth.getName())
                .orElseThrow(() -> new MobileApiException(403, "No brand partner profile for this login."));
        return new MobileDtos.Me(b.getEmail(), "BRAND_PARTNER", b.getBusinessName(), b.getPartnerCode(), b.getCity(),
                b.getServiceablePincodes(), null, null, b.getCommissionPercent(), null);
    }

    // ---------- rider ----------
    @GetMapping("/rider/deliveries")
    public List<MobileDtos.Delivery> deliveries(Authentication auth, @RequestParam(defaultValue = "open") String view) {
        var r = rider(auth);
        boolean all = "all".equalsIgnoreCase(view);
        return partners.listOrdersForDeliveryPartner(r).stream()
                .filter(o -> all || !List.of("DELIVERED").contains(o.getDeliveryStatus()) && !"CANCELLED".equals(o.getFulfillmentStatus()))
                .limit(all ? 50 : 100)
                .map(MobileApiController::delivery).toList();
    }

    @GetMapping("/rider/deliveries/{id}")
    public MobileDtos.Delivery delivery(Authentication auth, @PathVariable long id) {
        return delivery(ownDelivery(auth, id));
    }

    @PostMapping("/rider/deliveries/{id}/status")
    public MobileDtos.Delivery riderStep(Authentication auth, @PathVariable long id, @Valid @RequestBody MobileDtos.StatusChange req) {
        String action = req.action().trim().toUpperCase(Locale.ROOT);
        if (!RIDER_STEPS.contains(action)) throw new MobileApiException(400, "Unknown action. Use one of " + RIDER_STEPS + ".");
        if ("FAILED_ATTEMPT".equals(action) && (req.note() == null || req.note().isBlank()))
            throw new MobileApiException(400, "Say what happened when reporting a failed attempt.");
        ownDelivery(auth, id);
        return delivery(partners.deliveryPartnerOrderAction(id, auth.getName(), false, action, null, req.note(), null));
    }

    /** The customer reads out the code they received by email (or see in their account). */
    @PostMapping("/rider/deliveries/{id}/complete")
    public MobileDtos.Delivery complete(Authentication auth, @PathVariable long id, @Valid @RequestBody MobileDtos.CompleteDelivery req) {
        ownDelivery(auth, id);
        return delivery(partners.deliveryPartnerOrderAction(id, auth.getName(), false, "DELIVERED", req.code(),
                req.note(), req.cashCollectedRupees()));
    }

    // ---------- brand partner hub ----------
    @GetMapping("/partner/orders")
    public List<MobileDtos.HubOrder> hubOrders(Authentication auth) {
        var b = partners.findBrandPartnerByEmail(auth.getName())
                .orElseThrow(() -> new MobileApiException(403, "No brand partner profile for this login."));
        return partners.listOrdersForBrandPartner(b).stream().limit(100).map(MobileApiController::hubOrder).toList();
    }

    @PostMapping("/partner/orders/{id}/action")
    public MobileDtos.HubOrder hubAction(Authentication auth, @PathVariable long id, @Valid @RequestBody MobileDtos.HubAction req) {
        String action = req.action().trim().toUpperCase(Locale.ROOT);
        if (!HUB_STEPS.contains(action)) throw new MobileApiException(400, "Unknown action. Use one of " + HUB_STEPS + ".");
        return hubOrder(partners.brandPartnerOrderAction(id, auth.getName(), false, action));
    }

    // ---------- errors ----------
    @ExceptionHandler(MobileApiException.class)
    public ResponseEntity<MobileDtos.Error> mobileError(MobileApiException ex) {
        return ResponseEntity.status(ex.status()).body(new MobileDtos.Error(ex.status() == 401 ? "unauthorized"
                : ex.status() == 403 ? "forbidden" : ex.status() == 404 ? "not_found" : ex.status() == 429 ? "too_many_attempts" : "bad_request", ex.getMessage()));
    }

    @ExceptionHandler(InvalidDeliveryCodeException.class)
    public ResponseEntity<MobileDtos.Error> wrongCode(InvalidDeliveryCodeException ex) {
        return ResponseEntity.status(422).body(new MobileDtos.Error("wrong_delivery_code", ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<MobileDtos.Error> refused(IllegalArgumentException ex) {
        return ResponseEntity.status(409).body(new MobileDtos.Error("not_allowed", ex.getMessage()));
    }

    // ---------- helpers ----------
    private static boolean isRider(Authentication auth) {
        return auth.getAuthorities().stream().anyMatch(a -> "ROLE_DELIVERY_PARTNER".equals(a.getAuthority()));
    }

    private com.lucabrasi.backend.domain.DeliveryPartner rider(Authentication auth) {
        if (!isRider(auth)) throw new MobileApiException(403, "This call is for delivery partners.");
        return partners.findDeliveryPartnerByEmail(auth.getName())
                .orElseThrow(() -> new MobileApiException(403, "No delivery partner profile for this login."));
    }

    private CustomerOrder ownDelivery(Authentication auth, long id) {
        var r = rider(auth);
        var order = orders.findById(id).orElseThrow(() -> new MobileApiException(404, "Delivery not found."));
        if (!Objects.equals(order.getAssignedDeliveryPartnerId(), r.getId())) throw new MobileApiException(404, "Delivery not found.");
        return order;
    }

    private static String role(String role) {
        return "ROLE_DELIVERY_PARTNER".equals(role) ? "RIDER" : "BRAND_PARTNER";
    }

    private static List<MobileDtos.Item> items(CustomerOrder o) {
        return o.getItems().stream().map(i -> new MobileDtos.Item(i.getProductName(), i.getSize(), i.getColour(),
                i.getQuantity(), i.getProductImage())).toList();
    }

    static MobileDtos.Delivery delivery(CustomerOrder o) {
        boolean unpaid = List.of("PENDING", "FAILED").contains(o.getPaymentStatus());
        boolean codeRequired = o.getDeliveryOtp() != null && !o.getDeliveryOtp().isBlank();
        return new MobileDtos.Delivery(o.getId(), o.getOrderCode(), o.getDeliveryStatus(), o.getFulfillmentStatus(),
                o.getCustomerName(), o.getCustomerPhone(), o.getShippingAddress(), o.getCity(), o.getPincode(),
                o.getPaymentStatus(), unpaid ? o.getTotalRupees() : 0, o.getTotalRupees(), codeRequired,
                Math.max(0, PartnerOperationsService.MAX_DELIVERY_CODE_ATTEMPTS - o.getDeliveryOtpAttempts()),
                o.getDeliveryProofNote(), o.getCreatedAt(), items(o));
    }

    static MobileDtos.HubOrder hubOrder(CustomerOrder o) {
        return new MobileDtos.HubOrder(o.getId(), o.getOrderCode(), o.getFulfillmentStatus(), o.getDeliveryStatus(),
                o.getCustomerName(), o.getCity(), o.getPincode(), o.getTotalRupees(), o.getCreatedAt(), items(o));
    }
}
