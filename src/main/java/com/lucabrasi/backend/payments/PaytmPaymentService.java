package com.lucabrasi.backend.payments;

import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.repository.CustomerOrderRepository;
import com.lucabrasi.backend.service.OrderService;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class PaytmPaymentService {
    private final PaytmGatewayService gateway;
    private final PaytmSettlementService settlements;
    private final CustomerOrderRepository orders;
    private final OrderService orderService;

    public PaytmPaymentService(PaytmGatewayService gateway, PaytmSettlementService settlements,
            CustomerOrderRepository orders, OrderService orderService) {
        this.gateway = gateway;
        this.settlements = settlements;
        this.orders = orders;
        this.orderService = orderService;
    }

    public StorefrontDtos.VerifyPaymentResponse verify(PaymentDtos.VerifyPaytmRequest request) {
        orderService.trackOrder(request.orderCode(), request.contact());
        var order = orders.findByOrderCodeIgnoreCase(request.orderCode().trim()).orElseThrow();
        requirePaytmOrder(order);
        return settlements.apply(order.getId(), gateway.fetchStatus(order.getProviderOrderId(), order.getTotalPaise()));
    }

    public boolean validCallback(Map<String, String> params) { return gateway.verifyCallback(params); }

    public StorefrontDtos.VerifyPaymentResponse processCallback(Map<String, String> params) {
        if (!validCallback(params)) throw new IllegalArgumentException("Invalid Paytm callback.");
        var order = orders.findByPaymentProviderAndProviderOrderId("PAYTM", params.get("ORDERID"))
                .orElseThrow(() -> new IllegalArgumentException("Payment order not found."));
        requirePaytmOrder(order);
        var status = gateway.fetchStatus(order.getProviderOrderId(), order.getTotalPaise());
        String callbackTxn = params.get("TXNID");
        if ("PAID".equals(status.paymentStatus()) && callbackTxn != null && !callbackTxn.isBlank()
                && !callbackTxn.equals(status.transactionId())) throw new IllegalArgumentException("Payment reference mismatch.");
        return settlements.apply(order.getId(), status);
    }

    private void requirePaytmOrder(CustomerOrder order) {
        if (!"PAYTM".equals(order.getPaymentProvider()) || order.getProviderOrderId() == null)
            throw new IllegalArgumentException("This order does not use Paytm.");
    }
}
