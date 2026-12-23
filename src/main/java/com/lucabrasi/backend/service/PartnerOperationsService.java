package com.lucabrasi.backend.service;

import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.domain.*;
import com.lucabrasi.backend.repository.*;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PartnerOperationsService {

    private static final SecureRandom RANDOM = new SecureRandom();
    public static final int MAX_DELIVERY_CODE_ATTEMPTS = 5;

    private static String newDeliveryCode() {
        return String.format("%06d", RANDOM.nextInt(1_000_000));
    }

    private static boolean isClosed(CustomerOrder order) {
        return "DELIVERED".equals(order.getDeliveryStatus()) || "DELIVERED".equals(order.getFulfillmentStatus())
                || "CANCELLED".equals(order.getFulfillmentStatus());
    }

    private static void requireOpen(CustomerOrder order) {
        if (isClosed(order)) {
            throw new IllegalArgumentException("Order " + order.getOrderCode()
                    + " is already delivered or cancelled.");
        }
    }

    private final BrandPartnerRepository brandPartnerRepository;
    private final DeliveryPartnerRepository deliveryPartnerRepository;
    private final CollabRequestRepository collabRequestRepository;
    private final RefundPolicyRepository refundPolicyRepository;
    private final RefundRequestRepository refundRequestRepository;
    private final CustomerOrderRepository orderRepository;
    private final AdminUserRepository adminUserRepository;
    private final DealerCouponRepository couponRepository;
    private final PasswordEncoder passwordEncoder;
    private final StockService stockService;
    private final ActivityService activity;
    private com.lucabrasi.backend.mobile.MobileTokenService mobileTokens;
    private OrderEmailService orderEmails;
    private PinSettingsService pinSettings;
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @org.springframework.beans.factory.annotation.Autowired
    void setJdbc(org.springframework.jdbc.core.JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @org.springframework.beans.factory.annotation.Autowired
    void setPinSettings(PinSettingsService pinSettings) { this.pinSettings = pinSettings; }

    @org.springframework.beans.factory.annotation.Autowired
    void setOrderEmails(OrderEmailService orderEmails) { this.orderEmails = orderEmails; }

    @org.springframework.beans.factory.annotation.Autowired
    void setMobileTokens(com.lucabrasi.backend.mobile.MobileTokenService mobileTokens) { this.mobileTokens = mobileTokens; }

    public PartnerOperationsService(
            BrandPartnerRepository brandPartnerRepository,
            DeliveryPartnerRepository deliveryPartnerRepository,
            CollabRequestRepository collabRequestRepository,
            RefundPolicyRepository refundPolicyRepository,
            RefundRequestRepository refundRequestRepository,
            CustomerOrderRepository orderRepository,
            AdminUserRepository adminUserRepository,
            DealerCouponRepository couponRepository,
            PasswordEncoder passwordEncoder,
            StockService stockService,
            ActivityService activity) {
        this.brandPartnerRepository = brandPartnerRepository;
        this.deliveryPartnerRepository = deliveryPartnerRepository;
        this.collabRequestRepository = collabRequestRepository;
        this.refundPolicyRepository = refundPolicyRepository;
        this.refundRequestRepository = refundRequestRepository;
        this.orderRepository = orderRepository;
        this.adminUserRepository = adminUserRepository;
        this.couponRepository = couponRepository;
        this.passwordEncoder = passwordEncoder;
        this.stockService = stockService;
        this.activity = activity;
    }

    // ==================== BRAND PARTNERS ====================

    @Transactional(readOnly = true)
    public List<BrandPartner> listBrandPartners() {
        return brandPartnerRepository.findAllByOrderByCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public List<BrandPartner> listApprovedBrandPartners() {
        return brandPartnerRepository.findByStatusOrderByBusinessNameAsc("APPROVED");
    }

    @Transactional(readOnly = true)
    public Optional<BrandPartner> findBrandPartnerByEmail(String email) {
        return brandPartnerRepository.findByEmailIgnoreCase(email);
    }

    @Transactional
    public BrandPartner saveBrandPartner(
            Long id, String businessName, String contactName, String email, String phone,
            String city, String state, String pincode, String tier, String couponCode,
            int commissionPercent, String serviceablePincodes, String status, String notes,
            String portalPassword) {
        BrandPartner bp = id != null
                ? brandPartnerRepository.findById(id).orElseThrow(() -> new IllegalArgumentException("Brand partner not found: " + id))
                : new BrandPartner();
        boolean editing = bp.getId() != null;
        if (editing && email != null && !email.trim().equalsIgnoreCase(bp.getEmail())) {
            throw new IllegalArgumentException("A partner's email can't be changed. Add a new partner instead.");
        }
        requireLoginFree(email, "ROLE_BRAND_PARTNER", bp.getEmail());
        if (bp.getPartnerCode() == null || bp.getPartnerCode().isBlank()) {
            bp.setPartnerCode("BP-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT));
        }
        bp.setBusinessName(businessName.trim());
        bp.setContactName(contactName.trim());
        bp.setEmail(email.trim().toLowerCase(Locale.ROOT));
        bp.setPhone(phone.trim());
        bp.setCity(city.trim());
        bp.setState(state != null ? state.trim() : "");
        bp.setPincode(pincode != null ? pincode.trim() : "");
        bp.setTier(tier != null && !tier.isBlank() ? tier.trim().toUpperCase(Locale.ROOT) : "STARTER_35K");
        bp.setCouponCode(couponCode != null && !couponCode.isBlank() ? couponCode.trim().toUpperCase(Locale.ROOT) : null);
        bp.setCommissionPercent(Math.max(0, Math.min(50, commissionPercent)));
        bp.setServiceablePincodes(serviceablePincodes != null ? serviceablePincodes.trim() : "");
        if (status != null && !status.isBlank()) bp.setStatus(status.trim().toUpperCase(Locale.ROOT));
        else if (!editing) bp.setStatus("APPROVED");
        bp.setNotes(notes != null ? notes.trim() : "");
        BrandPartner saved = brandPartnerRepository.save(bp);

        if (portalPassword != null && !portalPassword.isBlank()) {
            provisionPortalAccount(saved.getEmail(), saved.getBusinessName(), portalPassword, "ROLE_BRAND_PARTNER",
                    "APPROVED".equals(saved.getStatus()));
        } else {
            syncPortalActiveState(saved.getEmail(), "ROLE_BRAND_PARTNER", "APPROVED".equals(saved.getStatus()));
        }
        boolean newPassword = portalPassword != null && !portalPassword.isBlank();
        activity.record(ActivityService.BRAND_PARTNER, saved.getPartnerCode(), editing ? "Details updated" : "Added",
                saved.getBusinessName() + " · PINs " + saved.getServiceablePincodes() + " · " + saved.getCommissionPercent()
                        + "% commission" + (newPassword ? (editing ? " · Portal password reset" : " · Portal login created") : ""));
        return saved;
    }

    @Transactional
    public BrandPartner updateBrandPartnerStatus(Long id, String status) {
        BrandPartner bp = brandPartnerRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Brand partner not found: " + id));
        String clean = status.trim().toUpperCase(Locale.ROOT);
        bp.setStatus(clean);
        BrandPartner saved = brandPartnerRepository.save(bp);
        syncPortalActiveState(saved.getEmail(), "ROLE_BRAND_PARTNER", "APPROVED".equals(clean));
        activity.record(ActivityService.BRAND_PARTNER, saved.getPartnerCode(), "Status changed", "Now " + clean);
        return saved;
    }

    // ==================== DELIVERY PARTNERS ====================

    @Transactional(readOnly = true)
    public List<DeliveryPartner> listDeliveryPartners() {
        return deliveryPartnerRepository.findAllByOrderByCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public List<DeliveryPartner> listActiveDeliveryPartners() {
        return deliveryPartnerRepository.findByActiveTrueOrderByFullNameAsc();
    }

    @Transactional(readOnly = true)
    public Optional<DeliveryPartner> findDeliveryPartnerByEmail(String email) {
        return deliveryPartnerRepository.findByEmailIgnoreCase(email);
    }

    @Transactional
    public DeliveryPartner saveDeliveryPartner(
            Long id, String fullName, String email, String phone, String vehicleType,
            String hubCity, String serviceablePincodes, int codLimitRupees, Boolean active,
            String notes, String portalPassword) {
        DeliveryPartner dp = id != null
                ? deliveryPartnerRepository.findById(id).orElseThrow(() -> new IllegalArgumentException("Delivery partner not found: " + id))
                : new DeliveryPartner();
        boolean editing = dp.getId() != null;
        if (editing && email != null && !email.trim().equalsIgnoreCase(dp.getEmail())) {
            throw new IllegalArgumentException("A rider's email can't be changed. Add a new rider instead.");
        }
        requireLoginFree(email, "ROLE_DELIVERY_PARTNER", dp.getEmail());
        if (dp.getPartnerCode() == null || dp.getPartnerCode().isBlank()) {
            dp.setPartnerCode("DP-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT));
        }
        dp.setFullName(fullName.trim());
        dp.setEmail(email.trim().toLowerCase(Locale.ROOT));
        dp.setPhone(phone.trim());
        dp.setVehicleType(vehicleType != null && !vehicleType.isBlank() ? vehicleType.trim().toUpperCase(Locale.ROOT) : "BIKE");
        dp.setHubCity(hubCity.trim());
        dp.setServiceablePincodes(serviceablePincodes != null ? serviceablePincodes.trim() : "");
        dp.setCodLimitRupees(Math.max(0, codLimitRupees));
        if (active != null) dp.setActive(active);
        else if (!editing) dp.setActive(true);
        dp.setNotes(notes != null ? notes.trim() : "");
        DeliveryPartner saved = deliveryPartnerRepository.save(dp);

        if (portalPassword != null && !portalPassword.isBlank()) {
            provisionPortalAccount(saved.getEmail(), saved.getFullName(), portalPassword, "ROLE_DELIVERY_PARTNER",
                    Boolean.TRUE.equals(saved.getActive()));
        } else {
            syncPortalActiveState(saved.getEmail(), "ROLE_DELIVERY_PARTNER", Boolean.TRUE.equals(saved.getActive()));
        }
        boolean newPassword = portalPassword != null && !portalPassword.isBlank();
        activity.record(ActivityService.RIDER, saved.getPartnerCode(), editing ? "Details updated" : "Added",
                saved.getFullName() + " · PINs " + saved.getServiceablePincodes() + " · cash limit ₹" + saved.getCodLimitRupees()
                        + (newPassword ? (editing ? " · Portal password reset" : " · Portal login created") : ""));
        return saved;
    }

    @Transactional
    public DeliveryPartner toggleDeliveryPartner(Long id) {
        DeliveryPartner dp = deliveryPartnerRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Delivery partner not found: " + id));
        boolean next = !Boolean.TRUE.equals(dp.getActive());
        dp.setActive(next);
        DeliveryPartner saved = deliveryPartnerRepository.save(dp);
        syncPortalActiveState(saved.getEmail(), "ROLE_DELIVERY_PARTNER", next);
        activity.record(ActivityService.RIDER, saved.getPartnerCode(), next ? "Activated" : "Paused", null);
        return saved;
    }

    @Transactional
    public DeliveryPartner settleDeliveryPartnerCod(Long id) {
        return settleDeliveryPartnerCod(id, null, null);
    }

    /** Records cash a rider handed over. Amount null means everything they hold. */
    @Transactional
    public DeliveryPartner settleDeliveryPartnerCod(Long id, Integer amountRupees, String note) {
        DeliveryPartner dp = deliveryPartnerRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Delivery partner not found: " + id));
        int held = dp.getCodCollectedRupees() == null ? 0 : dp.getCodCollectedRupees();
        int settled = amountRupees == null ? held : amountRupees;
        if (settled <= 0 || settled > held) {
            throw new IllegalArgumentException("Enter an amount between ₹1 and the ₹" + held + " this rider holds.");
        }
        dp.setCodCollectedRupees(held - settled);
        DeliveryPartner saved = deliveryPartnerRepository.save(dp);
        String cleanNote = note == null || note.isBlank() ? null : note.strip().substring(0, Math.min(300, note.strip().length()));
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        jdbc.update("INSERT INTO cod_settlements(rider_id,rider_name,amount_rupees,remaining_rupees,note,settled_by) VALUES(?,?,?,?,?,?)",
                saved.getId(), saved.getFullName(), settled, held - settled, cleanNote, auth == null ? "system" : auth.getName());
        activity.record(ActivityService.RIDER, saved.getPartnerCode(), "Cash settled",
                "₹" + settled + " handed over · ₹" + (held - settled) + " still held" + (cleanNote == null ? "" : " · " + cleanNote));
        return saved;
    }

    /** Commission is paid twice a month: orders delivered 1st-15th are paid on the 16th, the rest on the 1st. */
    public record SettlementCycle(LocalDate start, LocalDate end, LocalDate payOn) {
        public static SettlementCycle current() {
            LocalDate today = LocalDate.now(OrderService.INDIA);
            if (today.getDayOfMonth() <= 15) {
                return new SettlementCycle(today.withDayOfMonth(1), today.withDayOfMonth(15), today.withDayOfMonth(16));
            }
            return new SettlementCycle(today.withDayOfMonth(16), today.withDayOfMonth(today.lengthOfMonth()),
                    today.plusMonths(1).withDayOfMonth(1));
        }
    }

    public record PartnerPerformance(long orders30, long delivered30, long value30Rupees, long cycleDelivered,
                                     long cycleValueRupees, long commissionDueRupees) { }

    /** Per brand partner: last 30 days and the current settlement cycle. */
    @Transactional(readOnly = true)
    public Map<Long, PartnerPerformance> partnerPerformance() {
        SettlementCycle cycle = SettlementCycle.current();
        java.sql.Timestamp d30 = java.sql.Timestamp.from(Instant.now().minus(java.time.Duration.ofDays(30)));
        java.sql.Timestamp cs = java.sql.Timestamp.from(cycle.start().atStartOfDay(OrderService.INDIA).toInstant());
        java.sql.Timestamp ce = java.sql.Timestamp.from(cycle.end().plusDays(1).atStartOfDay(OrderService.INDIA).toInstant());
        Map<Long, PartnerPerformance> out = new HashMap<>();
        for (BrandPartner bp : brandPartnerRepository.findAllByOrderByCreatedAtDesc()) {
            var row = jdbc.queryForMap("SELECT "
                    + "COALESCE(SUM(CASE WHEN created_at >= ? THEN 1 ELSE 0 END),0) AS o30, "
                    + "COALESCE(SUM(CASE WHEN created_at >= ? AND delivery_status='DELIVERED' THEN 1 ELSE 0 END),0) AS d30, "
                    + "COALESCE(SUM(CASE WHEN created_at >= ? THEN total_paise ELSE 0 END),0) AS v30, "
                    + "COALESCE(SUM(CASE WHEN delivered_at >= ? AND delivered_at < ? THEN 1 ELSE 0 END),0) AS cd, "
                    + "COALESCE(SUM(CASE WHEN delivered_at >= ? AND delivered_at < ? THEN total_paise ELSE 0 END),0) AS cv "
                    + "FROM customer_orders WHERE assigned_brand_partner_id=? AND fulfillment_status<>'CANCELLED'",
                    d30, d30, d30, cs, ce, cs, ce, bp.getId());
            long cycleValue = ((Number) row.get("cv")).longValue() / 100;
            int pct = bp.getCommissionPercent() == null ? 0 : bp.getCommissionPercent();
            out.put(bp.getId(), new PartnerPerformance(((Number) row.get("o30")).longValue(), ((Number) row.get("d30")).longValue(),
                    ((Number) row.get("v30")).longValue() / 100, ((Number) row.get("cd")).longValue(), cycleValue, cycleValue * pct / 100));
        }
        return out;
    }

    public record CashSettlement(String riderName, int amountRupees, int remainingRupees, String note, String settledBy, Instant at) { }

    @Transactional(readOnly = true)
    public List<CashSettlement> recentSettlements(Long riderId) {
        return jdbc.query("SELECT rider_name,amount_rupees,remaining_rupees,note,settled_by,created_at FROM cod_settlements"
                        + (riderId == null ? "" : " WHERE rider_id=" + riderId.longValue()) + " ORDER BY created_at DESC, id DESC LIMIT 30",
                (rs, n) -> new CashSettlement(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getString(4), rs.getString(5),
                        rs.getTimestamp(6).toInstant()));
    }

    // ==================== ORDER ACCEPTANCE & PARTNER DISPATCH ====================

    @Transactional
    public CustomerOrder acceptOrder(Long orderId, String actorEmail) {
        CustomerOrder order = orderRepository.findForPaymentUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        order.setAcceptanceStatus("ACCEPTED");
        order.setAcceptedBy(actorEmail);
        order.setAcceptedAt(Instant.now());
        order.setRejectionReason(null);
        if ("CANCELLED".equals(order.getFulfillmentStatus())) {
            order.setFulfillmentStatus("CONFIRMED");
        }
        CustomerOrder saved = orderRepository.save(order);
        stockService.sync(saved);
        stockService.requireDispatchAllocation(saved);
        activity.record(ActivityService.ORDER, saved.getOrderCode(), "Accepted", null);
        return saved;
    }

    @Transactional
    public CustomerOrder rejectOrder(Long orderId, String actorEmail, String reason) {
        CustomerOrder order = orderRepository.findForPaymentUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        if(List.of("SHIPPED","IN_TRANSIT","DELIVERED").contains(order.getFulfillmentStatus()))
            throw new IllegalArgumentException("Dispatched orders require return handling rather than cancellation.");
        order.setAcceptanceStatus("REJECTED");
        order.setAcceptedBy(actorEmail);
        order.setAcceptedAt(Instant.now());
        order.setRejectionReason(reason != null && !reason.isBlank() ? reason.trim() : "Rejected by store operations");
        order.setFulfillmentStatus("CANCELLED");
        CustomerOrder saved = orderRepository.save(order);
        stockService.sync(saved);
        stockService.requireDispatchAllocation(saved);
        activity.record(ActivityService.ORDER, saved.getOrderCode(), "Rejected", saved.getRejectionReason());
        if ("PAID".equals(saved.getPaymentStatus()) && findOpenRefund(saved.getId()).isEmpty()) {
            RefundRequest rr = createRejectionRefund(saved);
            activity.record(ActivityService.ORDER, saved.getOrderCode(), "Refund request created",
                    rr.getRefundCode() + " for ₹" + saved.getTotalRupees() + " because the order was already paid");
        }
        return saved;
    }

    private static final List<String> OPEN_REFUND_STATUSES = List.of("REQUESTED", "APPROVED", "PICKUP_ASSIGNED");

    @Transactional(readOnly = true)
    public Optional<RefundRequest> findOpenRefund(Long orderId) {
        return refundRequestRepository.findByOrderIdOrderByCreatedAtDesc(orderId).stream()
                .filter(r -> OPEN_REFUND_STATUSES.contains(r.getStatus())).findFirst();
    }

    /** A paid order that is rejected owes the customer the full amount; staff issue it with the provider. */
    private RefundRequest createRejectionRefund(CustomerOrder order) {
        RefundRequest rr = new RefundRequest();
        rr.setRefundCode("RFD-" + LocalDate.now().getYear() + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT));
        rr.setOrderId(order.getId());
        rr.setOrderCode(order.getOrderCode());
        rr.setCustomerName(order.getCustomerName());
        rr.setCustomerContact(order.getCustomerEmail() + " / " + order.getCustomerPhone());
        rr.setRequestType("REFUND");
        rr.setReason("Order rejected after payment: " + order.getRejectionReason());
        rr.setRequestedAmountPaise(order.getTotalPaise());
        rr.setApprovedAmountPaise(order.getTotalPaise());
        rr.setPolicyCode("ORDER_REJECTED");
        rr.setStatus("APPROVED");
        rr.setAdminNote("Created automatically when the paid order was rejected. Issue the refund with "
                + order.getPaymentProvider() + ", then mark it REFUNDED.");
        rr.setDecidedBy("SYSTEM_ORDER_REJECTION");
        rr.setDecidedAt(Instant.now());
        return refundRequestRepository.save(rr);
    }

    /** Open stops per rider: assigned, not delivered and not cancelled. */
    @Transactional(readOnly = true)
    public Map<Long, Long> riderWorkloads() {
        Map<Long, Long> load = new HashMap<>();
        for (DeliveryPartner dp : deliveryPartnerRepository.findAllByOrderByCreatedAtDesc()) {
            load.put(dp.getId(), orderRepository.findByAssignedDeliveryPartnerIdOrderByCreatedAtDesc(dp.getId()).stream()
                    .filter(o -> !isClosed(o)).count());
        }
        return load;
    }

    @Transactional
    public DeliveryPartner setRiderCapacity(Long id, int maxActiveOrders) {
        DeliveryPartner dp = deliveryPartnerRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Delivery partner not found: " + id));
        int clean = Math.max(1, Math.min(50, maxActiveOrders));
        if (!Objects.equals(dp.getMaxActiveOrders(), clean)) {
            dp.setMaxActiveOrders(clean);
            activity.record(ActivityService.RIDER, dp.getPartnerCode(), "Capacity changed", clean + " open stops at a time");
        }
        return deliveryPartnerRepository.save(dp);
    }

    /** Null when this rider can take the order; otherwise why not (capacity, then cash). */
    @Transactional(readOnly = true)
    public String assignmentBlock(CustomerOrder order, DeliveryPartner dp) {
        long open = orderRepository.findByAssignedDeliveryPartnerIdOrderByCreatedAtDesc(dp.getId()).stream()
                .filter(o -> !o.getId().equals(order.getId()) && !isClosed(o)).count();
        int max = dp.getMaxActiveOrders() == null ? 5 : dp.getMaxActiveOrders();
        if (open >= max) return "Full: " + open + " of " + max + " open stops";
        return cashLimitBlock(order, dp);
    }

    /** Unpaid orders put cash in the rider's hands. Null when this rider can take the order. */
    @Transactional(readOnly = true)
    public String cashLimitBlock(CustomerOrder order, DeliveryPartner dp) {
        if (!List.of("PENDING", "FAILED").contains(order.getPaymentStatus())) return null;
        long held = dp.getCodCollectedRupees() == null ? 0 : dp.getCodCollectedRupees();
        long outstanding = orderRepository.findByAssignedDeliveryPartnerIdOrderByCreatedAtDesc(dp.getId()).stream()
                .filter(o -> !o.getId().equals(order.getId()) && !isClosed(o))
                .filter(o -> List.of("PENDING", "FAILED").contains(o.getPaymentStatus()))
                .mapToLong(CustomerOrder::getTotalRupees).sum();
        long limit = dp.getCodLimitRupees() == null ? 0 : dp.getCodLimitRupees();
        long exposure = held + outstanding + order.getTotalRupees();
        if (exposure <= limit) return null;
        return "Cash limit: holds ₹" + held + ", ₹" + outstanding + " more to collect on other orders, this order ₹"
                + order.getTotalRupees() + ", limit ₹" + limit;
    }

    @Transactional(readOnly = true)
    public Map<Long, String> cashLimitBlocks(CustomerOrder order, List<DeliveryPartner> riders) {
        Map<Long, String> blocks = new HashMap<>();
        riders.forEach(r -> { String b = assignmentBlock(order, r); if (b != null) blocks.put(r.getId(), b); });
        return blocks;
    }

    @Transactional
    public CustomerOrder assignPartnersToOrder(Long orderId, Long brandPartnerId, Long deliveryPartnerId, String actorEmail) {
        CustomerOrder order = orderRepository.findForPaymentUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        requireOpen(order);
        if ("PENDING_ACCEPTANCE".equals(order.getAcceptanceStatus())) {
            order.setAcceptanceStatus("ACCEPTED");
            order.setAcceptedBy(actorEmail);
            order.setAcceptedAt(Instant.now());
        }
        order.setAssignedBrandPartnerId(brandPartnerId);
        if (deliveryPartnerId != null) {
            DeliveryPartner dp = deliveryPartnerRepository.findById(deliveryPartnerId)
                    .orElseThrow(() -> new IllegalArgumentException("Delivery partner not found: " + deliveryPartnerId));
            boolean changedRider = !Objects.equals(order.getAssignedDeliveryPartnerId(), deliveryPartnerId);
            if (changedRider) {
                String block = assignmentBlock(order, dp);
                if (block != null) {
                    throw new IllegalArgumentException(dp.getFullName() + " can't take this order. " + block
                            + ". Choose another rider" + (block.startsWith("Cash") ? " or settle their cash." : " or raise their capacity."));
                }
            }
            order.setAssignedDeliveryPartnerId(dp.getId());
            if (changedRider || "UNASSIGNED".equals(order.getDeliveryStatus())) {
                order.setDeliveryStatus("ASSIGNED");
            }
            if (order.getDeliveryOtp() == null || order.getDeliveryOtp().isBlank()) {
                order.setDeliveryOtp(newDeliveryCode());
            }
            order.setCourierName(dp.getFullName() + " (" + dp.getPartnerCode() + ")");
        } else {
            order.setAssignedDeliveryPartnerId(null);
            order.setDeliveryStatus("UNASSIGNED");
        }
        CustomerOrder saved = orderRepository.save(order);
        String hub = brandPartnerId == null ? "Yamuna Nagar HQ"
                : brandPartnerRepository.findById(brandPartnerId).map(BrandPartner::getBusinessName).orElse("partner " + brandPartnerId);
        activity.record(ActivityService.ORDER, saved.getOrderCode(), "Assigned",
                "Hub: " + hub + " · Rider: " + (saved.getCourierName() != null && deliveryPartnerId != null ? saved.getCourierName() : "none"));
        return saved;
    }

    /** Replaces the code and clears the wrong-guess count, unlocking a blocked delivery. */
    @Transactional
    public CustomerOrder reissueDeliveryCode(Long orderId) {
        CustomerOrder order = orderRepository.findForPaymentUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        requireOpen(order);
        if (order.getAssignedDeliveryPartnerId() == null) {
            throw new IllegalArgumentException("Assign a delivery partner first.");
        }
        order.setDeliveryOtp(newDeliveryCode());
        order.setDeliveryOtpAttempts(0);
        CustomerOrder saved = orderRepository.save(order);
        activity.record(ActivityService.ORDER, saved.getOrderCode(), "New delivery code issued", null);
        return saved;
    }

    @Transactional(readOnly = true)
    public List<CustomerOrder> listOrdersForBrandPartner(BrandPartner bp) {
        return orderRepository.findByAssignedBrandPartnerIdOrderByCreatedAtDesc(bp.getId());
    }

    @Transactional(readOnly = true)
    public List<CustomerOrder> listOrdersForDeliveryPartner(DeliveryPartner dp) {
        return orderRepository.findByAssignedDeliveryPartnerIdOrderByCreatedAtDesc(dp.getId());
    }

    @Transactional
    public CustomerOrder brandPartnerOrderAction(Long orderId, String actorEmail, boolean isAdmin, String action) {
        CustomerOrder order = orderRepository.findForPaymentUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        if (!isAdmin) {
            BrandPartner bp = brandPartnerRepository.findByEmailIgnoreCase(actorEmail)
                    .orElseThrow(() -> new IllegalArgumentException("Brand partner profile not found."));
            if(!"APPROVED".equals(bp.getStatus())) throw new IllegalArgumentException("This partner is suspended.");
            if (!Objects.equals(order.getAssignedBrandPartnerId(), bp.getId())) {
                throw new IllegalArgumentException("This order is not assigned to your brand partner hub.");
            }
        }
        requireOpen(order);
        String act = action.trim().toUpperCase(Locale.ROOT);
        switch (act) {
            case "ACCEPT_HUB" -> {
                order.setAcceptanceStatus("ACCEPTED");
                order.setAcceptedBy(actorEmail);
                order.setAcceptedAt(Instant.now());
                order.setFulfillmentStatus("QUALITY_CHECKED");
            }
            case "MARK_PACKED" -> order.setFulfillmentStatus("PACKED");
            default -> throw new IllegalArgumentException("Unsupported brand partner action: " + action);
        }
        CustomerOrder saved = orderRepository.save(order);
        activity.record(ActivityService.ORDER, saved.getOrderCode(), "Hub: " + act.replace('_', ' ').toLowerCase(Locale.ROOT),
                "Fulfillment now " + saved.getFulfillmentStatus());
        stockService.sync(saved);
        stockService.requireDispatchAllocation(saved);
        return saved;
    }

    @Transactional(noRollbackFor = InvalidDeliveryCodeException.class)
    public CustomerOrder deliveryPartnerOrderAction(
            Long orderId, String actorEmail, boolean isAdmin, String action,
            String suppliedOtp, String proofNote, Integer codCollectedRupees) {
        // Locked so parallel requests cannot deliver twice or guess past the limit.
        CustomerOrder order = orderRepository.findForPaymentUpdate(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderId));
        DeliveryPartner dp = null;
        if (!isAdmin) {
            dp = deliveryPartnerRepository.findByEmailIgnoreCase(actorEmail)
                    .orElseThrow(() -> new IllegalArgumentException("Delivery partner profile not found."));
            if(!Boolean.TRUE.equals(dp.getActive())) throw new IllegalArgumentException("This delivery partner is paused.");
            if (!Objects.equals(order.getAssignedDeliveryPartnerId(), dp.getId())) {
                throw new IllegalArgumentException("This order is not assigned to your delivery queue.");
            }
        } else if (order.getAssignedDeliveryPartnerId() != null) {
            dp = deliveryPartnerRepository.findById(order.getAssignedDeliveryPartnerId()).orElse(null);
        }

        requireOpen(order);
        String act = action.trim().toUpperCase(Locale.ROOT);
        switch (act) {
            case "ACCEPT_DELIVERY" -> order.setDeliveryStatus("ACCEPTED_BY_RIDER");
            case "PICKED_UP" -> {
                order.setDeliveryStatus("PICKED_UP");
                order.setFulfillmentStatus("SHIPPED");
            }
            case "OUT_FOR_DELIVERY" -> {
                order.setDeliveryStatus("OUT_FOR_DELIVERY");
                order.setFulfillmentStatus("IN_TRANSIT");
            }
            case "DELIVERED" -> {
                if (order.getDeliveryOtp() != null && !order.getDeliveryOtp().isBlank()) {
                    if (order.getDeliveryOtpAttempts() >= MAX_DELIVERY_CODE_ATTEMPTS) {
                        throw new InvalidDeliveryCodeException(
                                "Too many wrong codes. Ask operations to send a new delivery code.");
                    }
                    if (suppliedOtp == null || !order.getDeliveryOtp().equals(suppliedOtp.trim())) {
                        order.setDeliveryOtpAttempts(order.getDeliveryOtpAttempts() + 1);
                        orderRepository.save(order);
                        throw new InvalidDeliveryCodeException("Wrong delivery code. "
                                + (MAX_DELIVERY_CODE_ATTEMPTS - order.getDeliveryOtpAttempts()) + " attempts left.");
                    }
                }
                order.setDeliveryStatus("DELIVERED");
                order.setFulfillmentStatus("DELIVERED");
                order.setDeliveredAt(Instant.now());
                if (proofNote != null && !proofNote.isBlank()) {
                    order.setDeliveryProofNote(proofNote.trim());
                }
                int codAmt = codCollectedRupees != null ? Math.max(0, codCollectedRupees) : 0;
                if (codAmt > 0) {
                    order.setCodCollectedPaise(codAmt * 100L);
                    // Short cash is recorded but leaves the order unpaid.
                    if (codAmt * 100L >= order.getTotalPaise()
                            && List.of("PENDING", "FAILED").contains(order.getPaymentStatus())) {
                        order.setPaymentStatus("PAID");
                    }
                }
                if (dp != null) {
                    dp.setDeliveriesCompleted((dp.getDeliveriesCompleted() == null ? 0 : dp.getDeliveriesCompleted()) + 1);
                    if (codAmt > 0) {
                        dp.setCodCollectedRupees((dp.getCodCollectedRupees() == null ? 0 : dp.getCodCollectedRupees()) + codAmt);
                    }
                    deliveryPartnerRepository.save(dp);
                }
            }
            case "FAILED_ATTEMPT" -> {
                order.setDeliveryStatus("FAILED_ATTEMPT");
                order.setDeliveryProofNote(proofNote != null && !proofNote.isBlank()
                        ? proofNote.trim()
                        : "Customer unavailable at doorstep");
            }
            default -> throw new IllegalArgumentException("Unsupported delivery action: " + action);
        }
        CustomerOrder saved = orderRepository.save(order);
        activity.record(ActivityService.ORDER, saved.getOrderCode(), "Rider: " + act.replace('_', ' ').toLowerCase(Locale.ROOT),
                "Delivery now " + saved.getDeliveryStatus()
                        + (saved.getCodCollectedPaise() != null && saved.getCodCollectedPaise() > 0 && "DELIVERED".equals(act)
                            ? " · cash collected ₹" + saved.getCodCollectedRupees() : ""));
        if (orderEmails != null) orderEmails.onChange(saved);
        stockService.sync(saved);
        stockService.requireDispatchAllocation(saved);
        return saved;
    }

    // ==================== COLLAB REQUESTS ====================

    @Transactional(readOnly = true)
    public List<CollabRequest> listCollabRequests() {
        return collabRequestRepository.findAllByOrderByCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public List<CollabRequest> listCollabRequestsByEmail(String email) {
        return collabRequestRepository.findByEmailIgnoreCaseOrderByCreatedAtDesc(email);
    }

    @Transactional
    public CollabRequest submitCollabRequest(
            String requesterName, String brandOrHandle, String email, String phone, String city,
            String collabType, String proposedBudgetOrTier, String proposalSummary, String portfolioUrl) {
        CollabRequest cr = new CollabRequest();
        cr.setRequestCode("CLB-" + LocalDate.now().getYear() + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT));
        cr.setRequesterName(requesterName.trim());
        cr.setBrandOrHandle(brandOrHandle.trim());
        cr.setEmail(email.trim().toLowerCase(Locale.ROOT));
        cr.setPhone(phone != null ? phone.trim() : "");
        cr.setCity(city != null ? city.trim() : "");
        cr.setCollabType(collabType != null && !collabType.isBlank() ? collabType.trim().toUpperCase(Locale.ROOT) : "BRAND_PARTNERSHIP");
        cr.setProposedBudgetOrTier(proposedBudgetOrTier != null ? proposedBudgetOrTier.trim() : "");
        cr.setProposalSummary(proposalSummary.trim());
        cr.setPortfolioUrl(portfolioUrl != null ? portfolioUrl.trim() : "");
        cr.setStatus("PENDING");
        return collabRequestRepository.save(cr);
    }

    @Transactional
    public CollabRequest decideCollabRequest(Long id, String status, String decisionNote, String actorEmail) {
        CollabRequest cr = collabRequestRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Collab request not found: " + id));
        cr.setStatus(status.trim().toUpperCase(Locale.ROOT));
        cr.setAdminDecisionNote(decisionNote != null ? decisionNote.trim() : "");
        cr.setDecidedBy(actorEmail);
        cr.setDecidedAt(Instant.now());
        CollabRequest saved = collabRequestRepository.save(cr);
        activity.record(ActivityService.COLLAB, saved.getRequestCode(), "Decision", saved.getStatus()
                + (saved.getAdminDecisionNote().isBlank() ? "" : " · " + saved.getAdminDecisionNote()));
        return saved;
    }

    // ==================== REFUND POLICIES & REFUND REQUESTS ====================

    @Transactional(readOnly = true)
    public List<RefundPolicy> listAllRefundPolicies() {
        return refundPolicyRepository.findAllByOrderByActiveDescPolicyCodeAsc();
    }

    @Transactional(readOnly = true)
    public List<RefundPolicy> listActiveRefundPolicies() {
        return refundPolicyRepository.findByActiveTrueOrderByPolicyCodeAsc();
    }

    @Transactional
    public RefundPolicy saveRefundPolicy(
            Long id, String policyCode, String title, String categoryScope,
            int returnWindowDays, int exchangeWindowDays, String refundMode,
            int restockingFeePercent, boolean requiresUnwornTags, boolean requiresBoxIntact,
            int autoApproveUnderRupees, String conditionsText, boolean active) {
        RefundPolicy pol = id != null
                ? refundPolicyRepository.findById(id).orElseThrow(() -> new IllegalArgumentException("Refund policy not found: " + id))
                : new RefundPolicy();
        pol.setPolicyCode(policyCode.trim().toUpperCase(Locale.ROOT));
        pol.setTitle(title.trim());
        pol.setCategoryScope(categoryScope.trim().toUpperCase(Locale.ROOT));
        pol.setReturnWindowDays(Math.max(0, returnWindowDays));
        pol.setExchangeWindowDays(Math.max(0, exchangeWindowDays));
        pol.setRefundMode(refundMode.trim().toUpperCase(Locale.ROOT));
        pol.setRestockingFeePercent(Math.max(0, Math.min(50, restockingFeePercent)));
        pol.setRequiresUnwornTags(requiresUnwornTags);
        pol.setRequiresBoxIntact(requiresBoxIntact);
        pol.setAutoApproveUnderRupees(Math.max(0, autoApproveUnderRupees));
        pol.setConditionsText(conditionsText.trim());
        pol.setActive(active);
        return refundPolicyRepository.save(pol);
    }

    @Transactional(readOnly = true)
    public List<RefundRequest> listRefundRequests() {
        return refundRequestRepository.findAllByOrderByCreatedAtDesc();
    }

    @Transactional
    public RefundRequest submitRefundRequest(String orderCode, String contact, String requestType, String reason, String policyCode) {
        CustomerOrder order = orderRepository.findByOrderCodeIgnoreCase(orderCode.trim())
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + orderCode));
        if (contact != null && !contact.isBlank()) {
            String clean = contact.trim().toLowerCase(Locale.ROOT);
            String phoneDigits = order.getCustomerPhone().replaceAll("\\D", "");
            String inputDigits = clean.replaceAll("\\D", "");
            boolean matches = order.getCustomerEmail().equalsIgnoreCase(clean)
                    || (!inputDigits.isBlank() && phoneDigits.endsWith(inputDigits));
            if (!matches) {
                throw new IllegalArgumentException("Contact email or phone does not match order " + orderCode);
            }
        }

        RefundPolicy matchedPolicy = (policyCode != null && !policyCode.isBlank())
                ? refundPolicyRepository.findByPolicyCodeIgnoreCase(policyCode.trim()).orElse(null)
                : refundPolicyRepository.findByActiveTrueOrderByPolicyCodeAsc().stream().findFirst().orElse(null);

        long requestedPaise = order.getTotalPaise();
        int feePct = matchedPolicy != null ? matchedPolicy.getRestockingFeePercent() : 0;
        long netPaise = Math.max(0L, requestedPaise - (requestedPaise * feePct / 100L));

        RefundRequest rr = new RefundRequest();
        rr.setRefundCode("RFD-" + LocalDate.now().getYear() + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT));
        rr.setOrderId(order.getId());
        rr.setOrderCode(order.getOrderCode());
        rr.setCustomerName(order.getCustomerName());
        rr.setCustomerContact(order.getCustomerEmail() + " / " + order.getCustomerPhone());
        rr.setRequestType(requestType != null && !requestType.isBlank() ? requestType.trim().toUpperCase(Locale.ROOT) : "REFUND");
        rr.setReason(reason.trim());
        rr.setRequestedAmountPaise(requestedPaise);
        rr.setApprovedAmountPaise(netPaise);
        rr.setPolicyCode(matchedPolicy != null ? matchedPolicy.getPolicyCode() : "STANDARD");

        if (matchedPolicy != null && matchedPolicy.getAutoApproveUnderRupees() > 0
                && (netPaise / 100L) <= matchedPolicy.getAutoApproveUnderRupees()) {
            rr.setStatus("APPROVED");
            rr.setAdminNote("Auto-approved under policy " + matchedPolicy.getPolicyCode());
            rr.setDecidedBy("SYSTEM_POLICY");
            rr.setDecidedAt(Instant.now());
        } else {
            rr.setStatus("REQUESTED");
        }
        return refundRequestRepository.save(rr);
    }

    @Transactional
    public RefundRequest decideRefundRequest(Long id, String status, Long approvedAmountRupees, String adminNote, String actorEmail) {
        RefundRequest rr = refundRequestRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Refund request not found: " + id));
        String cleanStatus = status.trim().toUpperCase(Locale.ROOT);
        rr.setStatus(cleanStatus);
        if (approvedAmountRupees != null && approvedAmountRupees >= 0) {
            rr.setApprovedAmountPaise(approvedAmountRupees * 100L);
        }
        rr.setAdminNote(adminNote != null ? adminNote.trim() : "");
        rr.setDecidedBy(actorEmail);
        rr.setDecidedAt(Instant.now());
        RefundRequest saved = refundRequestRepository.save(rr);

        if ("REFUNDED".equals(cleanStatus)) {
            orderRepository.findById(saved.getOrderId()).ifPresent(order -> {
                order.setPaymentStatus("REFUNDED");
                orderRepository.save(order);
            });
        }
        String refundDetail = saved.getRefundCode() + " → " + cleanStatus + " · approved ₹" + saved.getApprovedRupees()
                + (saved.getAdminNote() == null || saved.getAdminNote().isBlank() ? "" : " · " + saved.getAdminNote());
        activity.record(ActivityService.ORDER, saved.getOrderCode(), "Refund decision", refundDetail);
        activity.record(ActivityService.REFUND, saved.getRefundCode(), "Decision", refundDetail);
        return saved;
    }

    // ==================== LOCATION AVAILABILITY / SERVICEABILITY ====================

    @Transactional(readOnly = true)
    public StorefrontDtos.ServiceabilityDto checkLocationServiceability(String pincode) {
        String cleanPin = pincode == null ? "" : pincode.replaceAll("\\D", "");
        if (cleanPin.length() != 6) {
            return new StorefrontDtos.ServiceabilityDto(cleanPin, false, false, false, "Enter a valid 6-digit Indian PIN code.", List.of(), List.of());
        }
        var paused = pinSettings == null ? Optional.<String>empty() : pinSettings.pausedNote(cleanPin);
        if (paused.isPresent()) {
            return new StorefrontDtos.ServiceabilityDto(cleanPin, false, false, false,
                    "Deliveries to this PIN are paused" + (paused.get().isBlank() ? "." : ": " + paused.get()), List.of(), List.of());
        }
        List<String> matchedRiders = deliveryPartnerRepository.findByActiveTrueOrderByFullNameAsc().stream()
                .filter(dp -> matchesPincodeRules(cleanPin, dp.getServiceablePincodes()))
                .map(dp -> dp.getFullName() + " (" + dp.getHubCity() + ")")
                .toList();
        List<String> matchedPartners = brandPartnerRepository.findByStatusOrderByBusinessNameAsc("APPROVED").stream()
                .filter(bp -> matchesPincodeRules(cleanPin, bp.getServiceablePincodes()) || cleanPin.equals(bp.getPincode()))
                .map(bp -> bp.getBusinessName() + " (" + bp.getCity() + ")")
                .toList();

        boolean localExpress = !matchedRiders.isEmpty();
        boolean partialCod = localExpress || !matchedPartners.isEmpty();
        String eta = localExpress
                ? "Express Local Delivery available (Same / Next Day via Luca Brasi Delivery Partner)"
                : !matchedPartners.isEmpty()
                    ? "Fast Regional Dispatch available (2-3 business days via Partner Hub)"
                    : "Standard Pan-India Tracked Courier available (3-5 business days from Yamuna Nagar)";
        return new StorefrontDtos.ServiceabilityDto(cleanPin, true, localExpress, partialCod, eta, matchedRiders, matchedPartners);
    }

    public Map<String, Object> buildBrandPartnerMetrics(BrandPartner bp) {
        Map<String, Object> m = new LinkedHashMap<>();
        int couponUses = 0;
        if (bp.getCouponCode() != null && !bp.getCouponCode().isBlank()) {
            couponUses = couponRepository.findByCodeIgnoreCase(bp.getCouponCode())
                    .map(c -> c.getUsageCount() == null ? 0 : c.getUsageCount())
                    .orElse(0);
        }
        List<CustomerOrder> assigned = listOrdersForBrandPartner(bp);
        long assignedValueRupees = assigned.stream().mapToLong(CustomerOrder::getTotalRupees).sum();
        long estCommissionRupees = (assignedValueRupees * (bp.getCommissionPercent() == null ? 0 : bp.getCommissionPercent())) / 100L;
        m.put("couponUses", couponUses);
        m.put("assignedOrdersCount", assigned.size());
        m.put("assignedValueRupees", assignedValueRupees);
        m.put("estimatedCommissionRupees", estCommissionRupees);
        return m;
    }

    @Transactional(readOnly = true)
    public List<DeliveryPartner> eligibleDeliveryPartners(String pin) {
        if (pin == null || !pin.matches("[0-9]{6}")) return List.of();
        return deliveryPartnerRepository.findByActiveTrueOrderByFullNameAsc().stream()
                .filter(partner -> matchesPincodeRules(pin, partner.getServiceablePincodes())).toList();
    }

    @Transactional(readOnly = true)
    public List<BrandPartner> eligibleBrandPartners(String pin) {
        if (pin == null || !pin.matches("[0-9]{6}")) return List.of();
        return brandPartnerRepository.findByStatusOrderByBusinessNameAsc("APPROVED").stream()
                .filter(partner -> matchesPincodeRules(pin, partner.getServiceablePincodes())
                        || pin.equals(partner.getPincode())).toList();
    }

    private boolean matchesPincodeRules(String pin, String rulesCsv) {
        if (rulesCsv == null || rulesCsv.isBlank()) return false;
        for (String raw : rulesCsv.split("[,;\\s]+")) {
            String rule = raw.trim().replace("*", "");
            if (!rule.isEmpty() && pin.startsWith(rule)) {
                return true;
            }
        }
        return false;
    }

    /**
     * An email may only carry the login of the partner being saved. Without this check, onboarding a
     * partner with a staff or another partner's email replaced that account's role and password.
     */
    private void requireLoginFree(String email, String role, String currentPartnerEmail) {
        if (email == null || email.isBlank()) throw new IllegalArgumentException("Email is required.");
        String clean = email.trim().toLowerCase(Locale.ROOT);
        adminUserRepository.findByEmailIgnoreCase(clean).ifPresent(existing -> {
            boolean samePartner = role.equals(existing.getRole()) && clean.equalsIgnoreCase(currentPartnerEmail);
            if (!samePartner) {
                throw new IllegalArgumentException("This email already has a Luca Brasi login. Use a different email.");
            }
        });
        if (currentPartnerEmail == null || !clean.equalsIgnoreCase(currentPartnerEmail)) {
            boolean taken = "ROLE_BRAND_PARTNER".equals(role)
                    ? brandPartnerRepository.findByEmailIgnoreCase(clean).isPresent()
                    : deliveryPartnerRepository.findByEmailIgnoreCase(clean).isPresent();
            if (taken) throw new IllegalArgumentException("A partner with this email already exists.");
        }
    }

    private void provisionPortalAccount(String email, String fullName, String rawPassword, String role, boolean active) {
        if (rawPassword.length() < 8) {
            throw new IllegalArgumentException("Portal password must be at least 8 characters.");
        }
        AdminUser user = adminUserRepository.findByEmailIgnoreCase(email).orElseGet(AdminUser::new);
        if(user.getId()!=null&&!role.equals(user.getRole())) throw new IllegalArgumentException("This email already has a different Luca Brasi login.");
        user.setEmail(email.toLowerCase(Locale.ROOT));
        user.setFullName(fullName);
        user.setRole(role);
        user.setActive(active);
        boolean existing = user.getId() != null;
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        adminUserRepository.save(user);
        if (existing && mobileTokens != null) mobileTokens.revokeAll(user.getEmail());
    }

    private void syncPortalActiveState(String email, String expectedRole, boolean active) {
        adminUserRepository.findByEmailIgnoreCase(email).ifPresent(u -> {
            if (expectedRole.equals(u.getRole())) {
                u.setActive(active);
                adminUserRepository.save(u);
            }
        });
    }
}
