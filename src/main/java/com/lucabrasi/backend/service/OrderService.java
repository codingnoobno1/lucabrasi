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

    public OrderService(
            CustomerOrderRepository orderRepository,
            ProductRepository productRepository,
            PaymentEventRepository paymentEventRepository,
            CouponService couponService,
            StoreSettingsService settingsService,
            RazorpayGatewayService razorpayGatewayService,
            PaytmGatewayService paytmGatewayService,
            ObjectMapper objectMapper,
            StockService stockService) {
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.paymentEventRepository = paymentEventRepository;
        this.couponService = couponService;
        this.settingsService = settingsService;
        this.razorpayGatewayService = razorpayGatewayService;
        this.paytmGatewayService = paytmGatewayService;
        this.objectMapper = objectMapper;
        this.stockService = stockService;
    }

    @Transactional
    public StorefrontDtos.CreateOrderResponse createOrder(StorefrontDtos.CreateOrderRequest req) {
        return createOrder(req, null);
    }

    @Transactional
    public StorefrontDtos.CreateOrderResponse createOrder(StorefrontDtos.CreateOrderRequest req, Long customerAccountId) {
        String provider = req.paymentProvider() == null ? "RAZORPAY" : req.paymentProvider();
        if (!List.of("RAZORPAY", "PAYTM").contains(provider)) throw new IllegalArgumentException("Unsupported payment provider.");
        if (req.items() == null || req.items().isEmpty()) {
            throw new IllegalArgumentException("Order must contain at least one product item.");
        }

        // Duplicate order protection via client idempotency key
        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            var existing = orderRepository.findByIdempotencyKey(req.idempotencyKey().trim());
            if (existing.isPresent()) {
                CustomerOrder prev = existing.get();
                if (!java.util.Objects.equals(customerAccountId, prev.getCustomerAccountId())
                        || !provider.equals(prev.getPaymentProvider())
                        || !req.customerEmail().trim().equalsIgnoreCase(prev.getCustomerEmail())
                        || !req.customerPhone().trim().equals(prev.getCustomerPhone())) {
                    throw new IllegalArgumentException("Idempotency key does not match this checkout.");
                }
                PaymentDtos.PaytmCheckout checkout = "PAYTM".equals(provider) && canPay(prev)
                        ? paytmGatewayService.createTransaction(prev.getProviderOrderId(), prev.getTotalPaise()) : null;
                return response(prev, checkout);
            }
        }

        if ("PAYTM".equals(provider) && !paytmGatewayService.isConfigured()) throw new IllegalStateException("PAYMENT_NOT_CONFIGURED");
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
                    .orElseThrow(() -> new IllegalArgumentException("Product unavailable: " + line.productSlug()));

            int wanted = requested.merge(product.getId(), line.quantity(), Integer::sum);
            if (wanted > product.getStockQuantity()) {
                throw new IllegalArgumentException("Not enough stock for " + product.getName()
                        + " (" + product.getStockQuantity() + " left).");
            }

            OrderItem item = new OrderItem();
            item.setOrder(order);
            item.setProductId(product.getId());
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

        PaymentDtos.PaytmCheckout checkout = null;
        if ("RAZORPAY".equals(provider) && razorpayGatewayService.isConfigured()) {
            var providerOrder = razorpayGatewayService.createOrder(order.getTotalPaise(), order.getOrderCode(),
                    Map.of("order_code", order.getOrderCode(), "city", order.getCity()));
            order.setRazorpayOrderId(providerOrder.orderId());
            order.setProviderOrderId(providerOrder.orderId());
        } else if ("PAYTM".equals(provider)) {
            order.setProviderOrderId(order.getOrderCode());
            checkout = paytmGatewayService.createTransaction(order.getProviderOrderId(), order.getTotalPaise());
        }
        return response(orderRepository.save(order), checkout);
    }

    private boolean canPay(CustomerOrder order) {
        return List.of("PENDING", "FAILED").contains(order.getPaymentStatus())
                && !"CANCELLED".equals(order.getFulfillmentStatus()) && !"REJECTED".equals(order.getAcceptanceStatus());
    }

    private StorefrontDtos.CreateOrderResponse response(CustomerOrder order, PaymentDtos.PaytmCheckout checkout) {
        boolean configured = canPay(order) && ("PAYTM".equals(order.getPaymentProvider())
                ? checkout != null : razorpayGatewayService.isConfigured() && order.getRazorpayOrderId() != null);
        return new StorefrontDtos.CreateOrderResponse(order.getOrderCode(), configured,
                configured && "RAZORPAY".equals(order.getPaymentProvider()) ? razorpayGatewayService.keyId() : null,
                order.getRazorpayOrderId(), order.getTotalPaise(), order.getCurrency(), order.getSubtotalRupees(),
                order.getDiscountRupees(), order.getDeliveryRupees(), order.getTotalRupees(), order.getCouponCode(),
                configured ? "Complete secure payment using " + order.getPaymentProvider() + " checkout."
                        : ("PAID".equals(order.getPaymentStatus()) ? "Payment already verified." : "Order recorded; online checkout is unavailable."),
                order.getPaymentProvider(), order.getPaymentStatus(), checkout);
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

        long verifiedAmountPaise = order.getTotalPaise();
        order = orderRepository.findByRazorpayOrderIdForUpdate(req.razorpayOrderId())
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
        }
        return new StorefrontDtos.VerifyPaymentResponse(true, order.getOrderCode(), "PAID",
                "Payment verified & order " + order.getOrderCode() + " confirmed.");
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
    public Page<CustomerOrder> searchOrders(int page, String query, String status, String payment) {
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
            if ("PENDING_ACCEPTANCE".equals(status)) {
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
        CustomerOrder order = getOrder(orderId);
        if (paymentStatus != null && !paymentStatus.isBlank()) {
            order.setPaymentStatus(paymentStatus.trim().toUpperCase(Locale.ROOT));
        }
        if (fulfillmentStatus != null && !fulfillmentStatus.isBlank()) {
            order.setFulfillmentStatus(fulfillmentStatus.trim().toUpperCase(Locale.ROOT));
        }
        order.setCourierName(courierName != null && !courierName.isBlank() ? courierName.trim() : null);
        order.setTrackingNumber(trackingNumber != null && !trackingNumber.isBlank() ? trackingNumber.trim() : null);
        order.setTrackingUrl(trackingUrl != null && !trackingUrl.isBlank() ? trackingUrl.trim() : null);
        CustomerOrder saved = orderRepository.save(order);
        stockService.sync(saved);
        return saved;
    }

    private String digitsOnly(String input) {
        return input == null ? "" : input.replaceAll("\\D", "");
    }
}
