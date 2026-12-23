package com.lucabrasi.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.payments.PaytmGatewayService;
import com.lucabrasi.backend.payments.PaymentDtos;
import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.domain.OrderItem;
import com.lucabrasi.backend.domain.PaymentEvent;
import com.lucabrasi.backend.domain.Product;
import com.lucabrasi.backend.domain.StoreSettings;
import com.lucabrasi.backend.repository.CustomerOrderRepository;
import com.lucabrasi.backend.repository.PaymentEventRepository;
import com.lucabrasi.backend.repository.ProductRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

@Service
public class OrderService {

    @PersistenceContext
    private EntityManager entityManager;

    private static final List<String> FULFILLMENT_STEPS = List.of(
            "CONFIRMED", "QUALITY_CHECKED", "PACKED", "SHIPPED", "IN_TRANSIT", "DELIVERED"
    );

    private final CustomerOrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final PaymentEventRepository paymentEventRepository;
    private final CouponService couponService;
    private final StoreSettingsService settingsService;
    private final RazorpayGatewayService razorpayGatewayService;
    private final PaytmGatewayService paytmGatewayService;
    private final ObjectMapper objectMapper;
    private final StockService stockService;
    private final com.lucabrasi.backend.store.StoreCatalogService storeCatalog;
    private final CatalogService catalog;
    private final com.lucabrasi.backend.inventory.InventoryService inventory;
    private final org.springframework.transaction.support.TransactionTemplate checkoutTransactions;
    private ActivityService activity;
    private OrderEmailService orderEmails;
    private PinSettingsService pinSettings;

    @org.springframework.beans.factory.annotation.Autowired
    void setPinSettings(PinSettingsService pinSettings) { this.pinSettings = pinSettings; }

    @org.springframework.beans.factory.annotation.Autowired
    void setOrderEmails(OrderEmailService orderEmails) { this.orderEmails = orderEmails; }

    @org.springframework.beans.factory.annotation.Autowired
    void setActivity(ActivityService activity) { this.activity = activity; }

    public OrderService(
            CustomerOrderRepository orderRepository,
            ProductRepository productRepository,
            PaymentEventRepository paymentEventRepository,
            CouponService couponService,
            StoreSettingsService settingsService,
            RazorpayGatewayService razorpayGatewayService,
            PaytmGatewayService paytmGatewayService,
            ObjectMapper objectMapper,
            StockService stockService,com.lucabrasi.backend.store.StoreCatalogService storeCatalog,CatalogService catalog,
            com.lucabrasi.backend.inventory.InventoryService inventory,org.springframework.transaction.PlatformTransactionManager transactionManager) {
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.paymentEventRepository = paymentEventRepository;
        this.couponService = couponService;
        this.settingsService = settingsService;
        this.razorpayGatewayService = razorpayGatewayService;
        this.paytmGatewayService = paytmGatewayService;
        this.objectMapper = objectMapper;
        this.stockService = stockService;
        this.storeCatalog = storeCatalog;
        this.catalog = catalog;
        this.inventory=inventory;
        this.checkoutTransactions=new org.springframework.transaction.support.TransactionTemplate(transactionManager);
    }

    public StorefrontDtos.CreateOrderResponse createOrder(StorefrontDtos.CreateOrderRequest req) {
        return createOrder(req, null);
    }

    private record CheckoutStart(CustomerOrder order,boolean initialize,String token) {
        CheckoutStart(CustomerOrder order,boolean initialize) {this(order,initialize,order.getPaymentInitToken());}
    }

    public StorefrontDtos.CreateOrderResponse createOrder(StorefrontDtos.CreateOrderRequest req, Long customerAccountId) {
        CheckoutStart start;
        try {start=checkoutTransactions.execute(status->prepareCheckout(req,customerAccountId));}
        catch(org.springframework.dao.DataIntegrityViolationException collision) {
            if(req.idempotencyKey()==null||req.idempotencyKey().isBlank()) throw collision;
            start=checkoutTransactions.execute(status->prepareCheckout(req,customerAccountId));
        }
        CustomerOrder order=start.order();
        final String initializationToken=start.token();
        if(!start.initialize()) {
            var paytm="PAYTM".equals(order.getPaymentProvider())&&canPay(order)&&"READY".equals(order.getPaymentInitState())
                    ?paytmGatewayService.createTransaction(order.getProviderOrderId(),order.getTotalPaise()):null;
            return response(order,paytm);
        }
        try {
            // The reservation transaction is committed before either provider is contacted.
            var razorpay="RAZORPAY".equals(order.getPaymentProvider())&&razorpayGatewayService.isConfigured()
                    ?razorpayGatewayService.createOrder(order.getTotalPaise(),order.getOrderCode(),Map.of("order_code",order.getOrderCode(),"city",order.getCity())):null;
            var paytm="PAYTM".equals(order.getPaymentProvider())?paytmGatewayService.createTransaction(order.getProviderOrderId(),order.getTotalPaise()):null;
            CustomerOrder ready=checkoutTransactions.execute(status->{
                var saved=orderRepository.findForPaymentUpdate(order.getId()).orElseThrow();
                if(!java.util.Objects.equals(saved.getPaymentInitToken(),initializationToken)) return saved;
                if(razorpay!=null) {saved.setRazorpayOrderId(razorpay.orderId());saved.setProviderOrderId(razorpay.orderId());}
                saved.setPaymentInitState("READY");return orderRepository.save(saved);
            });
            return response(ready,paytm);
        } catch(RuntimeException failure) {
            checkoutTransactions.executeWithoutResult(status->{
                var failed=orderRepository.findForPaymentUpdate(order.getId()).orElseThrow();
                if(!"PAID".equals(failed.getPaymentStatus())&&java.util.Objects.equals(failed.getPaymentInitToken(),initializationToken)) {failed.setPaymentInitState("FAILED");inventory.release(failed,"RELEASED");}
            });
            throw new IllegalStateException("Payment could not be initialized. Try again shortly.");
        }
    }

    private CheckoutStart prepareCheckout(StorefrontDtos.CreateOrderRequest req,Long customerAccountId) {
        String provider = req.paymentProvider() == null ? "RAZORPAY" : req.paymentProvider();
        if (!List.of("RAZORPAY", "PAYTM").contains(provider)) throw new IllegalArgumentException("Unsupported payment provider.");
        if (req.items() == null || req.items().isEmpty() || req.items().size()>20) {
            throw new IllegalArgumentException("Order must contain at least one product item.");
        }

        // Duplicate order protection via client idempotency key
        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            var existing = orderRepository.findByIdempotencyKey(req.idempotencyKey().trim());
            if (existing.isPresent()) {
                CustomerOrder prev = orderRepository.findForPaymentUpdate(existing.get().getId()).orElseThrow();
                entityManager.refresh(prev,LockModeType.PESSIMISTIC_WRITE);
                if (!java.util.Objects.equals(customerAccountId, prev.getCustomerAccountId())
                        || !provider.equals(prev.getPaymentProvider())
                        || !sameCheckout(prev,req)
                        || !req.customerEmail().trim().equalsIgnoreCase(prev.getCustomerEmail())
                        || !req.customerPhone().trim().equals(prev.getCustomerPhone())) {
                    throw new IllegalArgumentException("Idempotency key does not match this checkout.");
                }
                if("PAID".equals(prev.getPaymentStatus())||"CANCELLED".equals(prev.getFulfillmentStatus())||"REJECTED".equals(prev.getAcceptanceStatus())) return new CheckoutStart(prev,false);
                if(prev.getCreatedAt().isBefore(java.time.Instant.now().minusSeconds(2700))) throw new IllegalArgumentException("This checkout expired. Start a new checkout.");
                inventory.reserve(prev);
                boolean ready="READY".equals(prev.getPaymentInitState())&&("PAYTM".equals(provider)||prev.getRazorpayOrderId()!=null);
                boolean initializing="INITIALIZING".equals(prev.getPaymentInitState())&&prev.getPaymentInitStartedAt()!=null&&prev.getPaymentInitStartedAt().isAfter(java.time.Instant.now().minusSeconds(120));
                if(ready||initializing) return new CheckoutStart(prev,false);
                prev.setPaymentInitState("INITIALIZING");prev.setPaymentInitStartedAt(java.time.Instant.now());
                prev.setPaymentInitToken(UUID.randomUUID().toString());
                return new CheckoutStart(prev,true);
            }
        }

        if ("PAYTM".equals(provider) && !paytmGatewayService.isConfigured()) throw new IllegalStateException("PAYMENT_NOT_CONFIGURED");
        var attributes=org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        String clientIp=attributes instanceof org.springframework.web.context.request.ServletRequestAttributes servlet?servlet.getRequest().getRemoteAddr():"direct-service";
        inventory.admit(req.customerEmail().trim(),clientIp);
        StoreSettings settings = settingsService.get();
        CustomerOrder order = new CustomerOrder();
        order.setCustomerAccountId(customerAccountId);
        order.setOrderCode("LBI-" + LocalDate.now().getYear() + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT));
        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            order.setIdempotencyKey(req.idempotencyKey().trim());
        }
        order.setCurrency("INR");
        order.setPaymentProvider(provider);
        order.setCustomerName(req.customerName().trim());
        order.setCustomerEmail(req.customerEmail().trim());
        order.setCustomerPhone(req.customerPhone().trim());
        order.setShippingAddress(req.shippingAddress().trim());
        order.setCity(req.city().trim());
        order.setState(req.state() != null ? req.state().trim() : "");
        order.setPincode(req.pincode().trim());
        order.setPaymentMethod(req.paymentMethod() != null ? req.paymentMethod().trim().toUpperCase(Locale.ROOT) : "UPI");
        order.setPaymentStatus("PENDING");
        order.setFulfillmentStatus("CONFIRMED");

        long subtotalRupees = 0;
        Map<Long, Integer> requested = new java.util.HashMap<>();
        for (StorefrontDtos.OrderItemRequest line : req.items()) {
            if (line.quantity() <= 0 || line.quantity() > 20) {
                throw new IllegalArgumentException("Item quantity must be between 1 and 20.");
            }
            Product product = productRepository.findBySlugIgnoreCase(line.productSlug())
                    .filter(p -> Boolean.TRUE.equals(p.getActive()))
                    .filter(p -> Boolean.TRUE.equals(p.getCategory().getActive()))
                    .orElseThrow(() -> new IllegalArgumentException("Product unavailable: " + line.productSlug()));

            if (line.size()==null || line.colour()==null || !catalog.parseSizes(product.getSizesJson()).contains(line.size().trim())
                    || catalog.parseColours(product.getColoursJson()).stream().noneMatch(c->c.name().equals(line.colour().trim()))) {
                throw new IllegalArgumentException("Choose an available size and colour for " + product.getName());
            }
            var listing=storeCatalog.checkoutListing(line.listingId(),product);
            if(order.getStoreId()!=null&&!order.getStoreId().equals(listing.store.getId())) throw new IllegalArgumentException("Checkout can contain products from only one store.");
            if(pinSettings!=null&&pinSettings.pausedNote(order.getPincode()).isPresent()) throw new IllegalArgumentException("We are not delivering to PIN " + order.getPincode() + " right now.");
            if(!storeCatalog.serves(listing.store,order.getPincode())) throw new IllegalArgumentException("This store does not deliver to that PIN code.");
            order.setStoreId(listing.store.getId());
            order.setStoreName(listing.store.getName());
            order.setStoreDealVersion(listing.store.getDealVersion());
            order.setCommissionPercent(listing.store.getCommissionPercent());

            OrderItem item = new OrderItem();
            item.setOrder(order);
            item.setProductId(product.getId());
            item.setListingId(listing.id);
            item.setVariantId(line.variantId());
            item.setProductSku(product.getSkuCode());
            item.setProductName(product.getName());
            item.setProductSlug(product.getSlug());
            item.setProductImage(product.getPrimaryImageUrl());
            item.setSize(line.size().trim());
            item.setColour(line.colour().trim());
            item.setQuantity(line.quantity());
            item.setUnitPricePaise(product.getPrice() * 100L);
            item.setMrpPaise(product.getMrp() * 100L);
            order.getItems().add(item);

            subtotalRupees += (long) product.getPrice() * line.quantity();
        }

        long discountRupees = 0;
        if (req.couponCode() != null && !req.couponCode().isBlank()) {
            CouponService.ValidationResult coupon = couponService.validate(req.couponCode(), (int) subtotalRupees);
            if (!coupon.valid()) {
                throw new IllegalArgumentException(coupon.message());
            }
            discountRupees = coupon.discountAmountRupees();
            order.setCouponCode(coupon.code());
        }

        long netMerchandise = Math.max(0, subtotalRupees - discountRupees);
        long deliveryRupees = netMerchandise >= settings.getFreeDeliveryThreshold() ? 0 : settings.getFlatDeliveryFee();
        long totalRupees = netMerchandise + deliveryRupees;

        order.setSubtotalPaise(subtotalRupees * 100L);
        order.setDiscountPaise(discountRupees * 100L);
        order.setDeliveryPaise(deliveryRupees * 100L);
        order.setTotalPaise(totalRupees * 100L);

        order.setPaymentInitState("INITIALIZING");order.setPaymentInitStartedAt(java.time.Instant.now());
        order.setPaymentInitToken(UUID.randomUUID().toString());
        if("PAYTM".equals(provider)) order.setProviderOrderId(order.getOrderCode());
        orderRepository.saveAndFlush(order);
        inventory.reserve(order);
        return new CheckoutStart(order,true);
    }

    private static String startToken(CustomerOrder order) {return order.getPaymentInitToken();}

    private boolean canPay(CustomerOrder order) {
        return "HELD".equals(order.getInventoryState()) && order.getReservationExpiresAt()!=null && order.getReservationExpiresAt().isAfter(java.time.Instant.now())
                && List.of("PENDING", "FAILED").contains(order.getPaymentStatus())
                && !"CANCELLED".equals(order.getFulfillmentStatus()) && !"REJECTED".equals(order.getAcceptanceStatus());
    }

    private StorefrontDtos.CreateOrderResponse response(CustomerOrder order, PaymentDtos.PaytmCheckout checkout) {
        boolean configured = "READY".equals(order.getPaymentInitState()) && canPay(order) && ("PAYTM".equals(order.getPaymentProvider())
                ? checkout != null : razorpayGatewayService.isConfigured() && order.getRazorpayOrderId() != null);
        return new StorefrontDtos.CreateOrderResponse(order.getOrderCode(), configured,
                configured && "RAZORPAY".equals(order.getPaymentProvider()) ? razorpayGatewayService.keyId() : null,
                order.getRazorpayOrderId(), order.getTotalPaise(), order.getCurrency(), order.getSubtotalRupees(),
                order.getDiscountRupees(), order.getDeliveryRupees(), order.getTotalRupees(), order.getCouponCode(),
                configured ? "Complete secure payment using " + order.getPaymentProvider() + " checkout."
                        : ("PAID".equals(order.getPaymentStatus()) ? "Payment already verified." : "Order recorded; online checkout is unavailable."),
                order.getPaymentProvider(), order.getPaymentStatus(), checkout,order.getInventoryState(),order.getReservationExpiresAt()==null?null:order.getReservationExpiresAt().toString());
    }

    @Transactional
    public StorefrontDtos.VerifyPaymentResponse verifyPayment(StorefrontDtos.VerifyPaymentRequest req) {
        CustomerOrder order = orderRepository.findByRazorpayOrderId(req.razorpayOrderId())
                .orElseThrow(() -> new IllegalArgumentException("Order not found for Razorpay order ID."));

        if (!"RAZORPAY".equals(order.getPaymentProvider())) throw new IllegalArgumentException("This order does not use Razorpay.");
        boolean sigOk = razorpayGatewayService.verifyCheckoutSignature(
                req.razorpayOrderId(), req.razorpayPaymentId(), req.razorpaySignature());
        boolean captured = sigOk && razorpayGatewayService.isPaymentCaptured(
                req.razorpayPaymentId(), req.razorpayOrderId(), order.getTotalPaise());

        if (!captured) {
            return new StorefrontDtos.VerifyPaymentResponse(false, order.getOrderCode(), order.getPaymentStatus(),
                    "Payment signature or capture verification failed.");
        }

        return settleRazorpayCapture(req.razorpayOrderId(), req.razorpayPaymentId(), order.getTotalPaise());
    }

    /** Marks an order paid once Razorpay has confirmed a captured payment of the exact amount. */
    @Transactional
    public StorefrontDtos.VerifyPaymentResponse settleRazorpayCapture(String razorpayOrderId, String razorpayPaymentId, long verifiedAmountPaise) {
        StorefrontDtos.VerifyPaymentRequest req = new StorefrontDtos.VerifyPaymentRequest(razorpayOrderId, razorpayPaymentId, null);
        CustomerOrder order = orderRepository.findByRazorpayOrderIdForUpdate(req.razorpayOrderId())
                .orElseThrow(() -> new IllegalArgumentException("Order not found for Razorpay order ID."));
        entityManager.refresh(order, LockModeType.PESSIMISTIC_WRITE);
        if (order.getTotalPaise() != verifiedAmountPaise) {
            throw new IllegalStateException("Order amount changed during payment verification.");
        }
        if ("REFUNDED".equals(order.getPaymentStatus())) {
            return new StorefrontDtos.VerifyPaymentResponse(false, order.getOrderCode(), "REFUNDED",
                    "This order has already been refunded.");
        }
        if (!"PAID".equals(order.getPaymentStatus())) {
            order.setPaymentStatus("PAID");
            order.setRazorpayPaymentId(req.razorpayPaymentId());
            order.setProviderPaymentId(req.razorpayPaymentId());
            orderRepository.save(order);
            couponService.incrementUsage(order.getCouponCode());
            stockService.sync(order);
            if (orderEmails != null) orderEmails.onChange(order);
        }
        return new StorefrontDtos.VerifyPaymentResponse(true, order.getOrderCode(), "PAID",
                order.hasStockShortage()?"Payment received. Inventory needs operations review.":"Payment verified & order " + order.getOrderCode() + " confirmed.",order.getInventoryState());
    }

    @Transactional
    public boolean processWebhook(String rawPayload, String signatureHeader, String eventIdHeader) {
        if (!razorpayGatewayService.verifyWebhookSignature(rawPayload, signatureHeader)) {
            return false;
        }
        try {
            JsonNode root = objectMapper.readTree(rawPayload);
            String eventType = root.path("event").asText("unknown");
            JsonNode paymentEntity = root.path("payload").path("payment").path("entity");
            String rzpOrderId = paymentEntity.path("order_id").asText("");
            String rzpPaymentId = paymentEntity.path("id").asText("");
            String eventId = (eventIdHeader != null && !eventIdHeader.isBlank())
                    ? eventIdHeader
                    : eventType + ":" + rzpOrderId + ":" + rzpPaymentId;

            if ("payment.captured".equalsIgnoreCase(eventType)
                    && (rzpOrderId.isBlank() || rzpPaymentId.isBlank()
                        || !paymentEntity.path("amount").isIntegralNumber()
                        || !paymentEntity.path("amount").canConvertToLong()
                        || paymentEntity.path("amount").asLong() <= 0
                        || paymentEntity.path("currency").asText("").isBlank())) {
                return false;
            }

            if (paymentEventRepository.existsByProviderEventId(eventId)) {
                return true; // Idempotent replay
            }

            PaymentEvent evt = new PaymentEvent();
            evt.setProviderEventId(eventId);
            evt.setEventType(eventType);
            evt.setRazorpayOrderId(rzpOrderId);
            evt.setRazorpayPaymentId(rzpPaymentId);
            evt.setProviderOrderId(rzpOrderId);
            evt.setProviderPaymentId(rzpPaymentId);
            evt.setPayloadJson(rawPayload);
            paymentEventRepository.save(evt);

            if ("payment.captured".equalsIgnoreCase(eventType) && !rzpOrderId.isBlank()) {
                long paidAmountPaise = paymentEntity.path("amount").asLong(-1L);
                String paidCurrency = paymentEntity.path("currency").asText("");
                orderRepository.findByRazorpayOrderIdForUpdate(rzpOrderId).ifPresent(order -> {
                    boolean amountMatches = paidAmountPaise == order.getTotalPaise();
                    boolean currencyMatches = paidCurrency.equalsIgnoreCase(order.getCurrency() == null ? "INR" : order.getCurrency());
                    if ("RAZORPAY".equals(order.getPaymentProvider()) && amountMatches && currencyMatches
                            && ("PENDING".equals(order.getPaymentStatus()) || "FAILED".equals(order.getPaymentStatus()))) {
                        order.setPaymentStatus("PAID");
                        order.setRazorpayPaymentId(rzpPaymentId);
                        order.setProviderPaymentId(rzpPaymentId);
                        orderRepository.save(order);
                        couponService.incrementUsage(order.getCouponCode());
                        stockService.sync(order);
                        if (orderEmails != null) orderEmails.onChange(order);
                    }
                });
            } else if ("payment.failed".equalsIgnoreCase(eventType) && !rzpOrderId.isBlank()) {
                orderRepository.findByRazorpayOrderIdForUpdate(rzpOrderId).ifPresent(order -> {
                    // Never downgrade an already PAID order
                    if ("RAZORPAY".equals(order.getPaymentProvider()) && "PENDING".equals(order.getPaymentStatus())) {
                        order.setPaymentStatus("FAILED");
                        orderRepository.save(order);
                    }
                });
            }
            return true;
        } catch (JsonProcessingException ex) {
            return false;
        }
    }

    @Transactional(readOnly = true)
    public StorefrontDtos.OrderTrackingDto trackOrder(String orderCode, String contact) {
        CustomerOrder order = orderRepository.findByOrderCodeIgnoreCase(orderCode.trim())
                .orElseThrow(() -> new IllegalArgumentException("No order found with code: " + orderCode));

        String cleanContact = contact == null ? "" : contact.trim().toLowerCase(Locale.ROOT);
        String phoneDigits = digitsOnly(cleanContact);
        String storedPhoneDigits = digitsOnly(order.getCustomerPhone());
        boolean validPhone = cleanContact.matches("[+0-9 ()-]+")
                && phoneDigits.length() >= 10 && storedPhoneDigits.length() >= 10
                && (storedPhoneDigits.equals(phoneDigits)
                    || (phoneDigits.length() == 10 && storedPhoneDigits.endsWith(phoneDigits))
                    || (storedPhoneDigits.length() == 10 && phoneDigits.endsWith(storedPhoneDigits)));
        boolean contactMatches = !cleanContact.isBlank()
                && (order.getCustomerEmail().equalsIgnoreCase(cleanContact) || validPhone);
        if (!contactMatches) {
            throw new IllegalArgumentException("Contact details do not match this order.");
        }

        int currentIndex = Math.max(0, FULFILLMENT_STEPS.indexOf(order.getFulfillmentStatus()));
        List<StorefrontDtos.TrackingMilestoneDto> milestones = List.of(
                new StorefrontDtos.TrackingMilestoneDto("01", "Order confirmed", "Order recorded and awaiting/verified payment.", currentIndex >= 0),
                new StorefrontDtos.TrackingMilestoneDto("02", "Quality checked", "Inspected for leather, stitching and sizing in Yamuna Nagar.", currentIndex >= 1),
                new StorefrontDtos.TrackingMilestoneDto("03", "Packed with care", "Sealed in protective Luca Brasi presentation packaging.", currentIndex >= 2),
                new StorefrontDtos.TrackingMilestoneDto("04", "Courier handover", "Handed over to our tracked Pan-India courier partner.", currentIndex >= 3),
                new StorefrontDtos.TrackingMilestoneDto("05", "In transit", "Moving through regional hubs toward " + order.getCity() + ".", currentIndex >= 4),
                new StorefrontDtos.TrackingMilestoneDto("06", "Delivered", "Delivered to " + order.getCity() + " (" + order.getPincode() + ").", currentIndex >= 5)
        );

        return new StorefrontDtos.OrderTrackingDto(
                order.getOrderCode(),
                order.getCustomerName(),
                order.getCity(),
                order.getPincode(),
                order.getPaymentStatus(),
                order.getFulfillmentStatus(),
                order.getTotalRupees(),
                order.getCourierName(),
                order.getTrackingNumber(),
                order.getTrackingUrl(),
                order.getCreatedAt().toString(),
                milestones
        );
    }

    @Transactional(readOnly = true)
    public List<CustomerOrder> listAllOrders() {
        return orderRepository.findAllByOrderByCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public Page<CustomerOrder> listOrdersPage(int page) {
        return orderRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(Math.max(0, page), 25));
    }

    @Transactional(readOnly = true)
    /** Admin order filters. Dates are whole days in India time; null means no limit. */
    public record OrderFilter(String query, String status, String payment, java.time.LocalDate from, java.time.LocalDate to,
                              Long brandPartnerId, Long riderId) {
        public static OrderFilter of(String query, String status, String payment) {
            return new OrderFilter(query, status, payment, null, null, null, null);
        }
    }

    public static final java.time.ZoneId INDIA = java.time.ZoneId.of("Asia/Kolkata");

    @Transactional(readOnly = true)
    public Page<CustomerOrder> searchOrders(int page, String query, String status, String payment) {
        return searchOrders(page, OrderFilter.of(query, status, payment));
    }

    @Transactional(readOnly = true)
    public Page<CustomerOrder> searchOrders(int page, OrderFilter f) {
        String query = f.query(), status = f.status(), payment = f.payment();
        String text = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        return orderRepository.findAll((root, cq, cb) -> {
            var predicate = cb.conjunction();
            if (!text.isEmpty()) {
                predicate = cb.and(predicate, cb.or(
                        cb.gt(cb.locate(cb.lower(root.get("orderCode")), text), 0),
                        cb.gt(cb.locate(cb.lower(root.get("customerName")), text), 0),
                        cb.gt(cb.locate(cb.lower(root.get("customerEmail")), text), 0),
                        cb.gt(cb.locate(root.get("customerPhone"), text), 0),
                        cb.gt(cb.locate(root.get("pincode"), text), 0)));
            }
            if (f.from() != null) {
                predicate = cb.and(predicate, cb.greaterThanOrEqualTo(root.get("createdAt"), f.from().atStartOfDay(INDIA).toInstant()));
            }
            if (f.to() != null) {
                predicate = cb.and(predicate, cb.lessThan(root.get("createdAt"), f.to().plusDays(1).atStartOfDay(INDIA).toInstant()));
            }
            if (f.brandPartnerId() != null) {
                predicate = cb.and(predicate, cb.equal(root.get("assignedBrandPartnerId"), f.brandPartnerId()));
            }
            if (f.riderId() != null) {
                predicate = cb.and(predicate, cb.equal(root.get("assignedDeliveryPartnerId"), f.riderId()));
            }
            if ("PREPARING".equals(status)) {
                predicate = cb.and(predicate, cb.equal(root.get("acceptanceStatus"), "ACCEPTED"),
                        root.get("fulfillmentStatus").in("CONFIRMED", "QUALITY_CHECKED"));
            } else if ("UNASSIGNED".equals(status)) {
                predicate = cb.and(predicate, cb.equal(root.get("fulfillmentStatus"), "PACKED"),
                        cb.isNull(root.get("assignedDeliveryPartnerId")));
            } else if ("EXCEPTIONS".equals(status)) {
                predicate = cb.and(predicate, cb.notEqual(root.get("fulfillmentStatus"), "CANCELLED"), cb.or(
                        cb.equal(root.get("deliveryStatus"), "FAILED_ATTEMPT"),
                        cb.equal(root.get("paymentStatus"), "FAILED"),
                        cb.equal(root.get("inventoryState"), "RECOVERY_REQUIRED")));
            } else if ("PENDING_ACCEPTANCE".equals(status)) {
                predicate = cb.and(predicate, cb.equal(root.get("acceptanceStatus"), status));
            } else if (List.of("CONFIRMED", "QUALITY_CHECKED", "PACKED", "SHIPPED", "IN_TRANSIT", "DELIVERED", "CANCELLED").contains(status)) {
                predicate = cb.and(predicate, cb.equal(root.get("fulfillmentStatus"), status));
            }
            if (List.of("PENDING", "PAID", "FAILED", "REFUNDED").contains(payment)) {
                predicate = cb.and(predicate, cb.equal(root.get("paymentStatus"), payment));
            }
            return predicate;
        }, PageRequest.of(Math.max(0, page), 25,
                org.springframework.data.domain.Sort.by("createdAt", "id").descending()));
    }

    @Transactional(readOnly = true)
    public CustomerOrder getOrder(Long id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Order not found: " + id));
    }

    @Transactional
    public CustomerOrder updateFulfillment(Long orderId, String paymentStatus, String fulfillmentStatus,
                                           String courierName, String trackingNumber, String trackingUrl) {
        CustomerOrder order = orderRepository.findForPaymentUpdate(orderId).orElseThrow(()->new IllegalArgumentException("Order not found."));
        if("CANCELLED".equalsIgnoreCase(fulfillmentStatus) && List.of("SHIPPED","IN_TRANSIT","DELIVERED").contains(order.getFulfillmentStatus()))
            throw new IllegalArgumentException("Dispatched orders require return handling rather than cancellation.");
        if("DELIVERED".equals(order.getFulfillmentStatus()) && fulfillmentStatus!=null && !fulfillmentStatus.isBlank() && !"DELIVERED".equalsIgnoreCase(fulfillmentStatus))
            throw new IllegalArgumentException("Delivered orders cannot be reopened through fulfillment settings.");
        if (paymentStatus != null && !paymentStatus.isBlank()) {
            order.setPaymentStatus(paymentStatus.trim().toUpperCase(Locale.ROOT));
        }
        if (fulfillmentStatus != null && !fulfillmentStatus.isBlank()) {
            order.setFulfillmentStatus(fulfillmentStatus.trim().toUpperCase(Locale.ROOT));
        }
        order.setCourierName(courierName != null && !courierName.isBlank() ? courierName.trim() : null);
        order.setTrackingNumber(trackingNumber != null && !trackingNumber.isBlank() ? trackingNumber.trim() : null);
        String before = order.getFulfillmentStatus() + "/" + order.getPaymentStatus();
        order.setTrackingUrl(trackingUrl != null && !trackingUrl.isBlank() ? trackingUrl.trim() : null);
        CustomerOrder saved = orderRepository.save(order);
        stockService.sync(saved);
        stockService.requireDispatchAllocation(saved);
        if (orderEmails != null) orderEmails.onChange(saved);
        if (activity != null) {
            activity.record(ActivityService.ORDER, saved.getOrderCode(), "Fulfillment updated",
                    before + " → " + saved.getFulfillmentStatus() + "/" + saved.getPaymentStatus()
                            + (saved.getCourierName() != null ? " · courier " + saved.getCourierName() : "")
                            + (saved.getTrackingNumber() != null ? " · AWB " + saved.getTrackingNumber() : ""));
        }
        return saved;
    }

    @Transactional
    public CustomerOrder retryStock(Long id) {
        CustomerOrder order=orderRepository.findForPaymentUpdate(id).orElseThrow(()->new IllegalArgumentException("Order not found."));
        stockService.retry(order);
        return order;
    }

    private boolean sameCheckout(CustomerOrder order,StorefrontDtos.CreateOrderRequest request) {
        if(!checkoutText(order.getShippingAddress()).equals(checkoutText(request.shippingAddress()))
                || !checkoutText(order.getPincode()).equals(checkoutText(request.pincode()))
                || !checkoutText(order.getCouponCode()).equalsIgnoreCase(checkoutText(request.couponCode()))) return false;
        var remaining=new java.util.ArrayList<>(order.getItems());
        for(var line:request.items()) {
            var match=remaining.stream().filter(item->item.getProductSlug().equals(line.productSlug())
                    && item.getSize().equals(checkoutText(line.size())) && item.getColour().equals(checkoutText(line.colour()))
                    && item.getQuantity()==line.quantity()
                    && (line.listingId()!=null?line.listingId().equals(item.getListingId()):Long.valueOf(1).equals(order.getStoreId())))
                    .findFirst();
            if(match.isEmpty()) return false;
            remaining.remove(match.get());
        }
        return remaining.isEmpty();
    }
    private static String checkoutText(String value) { return value==null?"":value.strip(); }

    private String digitsOnly(String input) {
        return input == null ? "" : input.replaceAll("\\D", "");
    }
}
