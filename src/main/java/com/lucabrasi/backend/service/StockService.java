package com.lucabrasi.backend.service;

import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.repository.CustomerOrderRepository;
import com.lucabrasi.backend.repository.ProductRepository;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stock leaves the shelf once per order: when it is first paid or packed/shipped, whichever comes
 * first. Unpaid checkouts hold nothing. Cancelling or rejecting the order puts the stock back.
 */
@Service
public class StockService {
    private static final Logger LOG = LoggerFactory.getLogger(StockService.class);
    private static final List<String> LEFT_THE_SHELF = List.of("PACKED", "SHIPPED", "IN_TRANSIT", "DELIVERED");

    private final CustomerOrderRepository orders;
    private final ProductRepository products;

    public StockService(CustomerOrderRepository orders, ProductRepository products) {
        this.orders = orders;
        this.products = products;
    }

    /** Call after any change to an order's payment, fulfillment or acceptance state. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void sync(CustomerOrder order) {
        if ("CANCELLED".equals(order.getFulfillmentStatus()) || "REJECTED".equals(order.getAcceptanceStatus())) {
            if (orders.releaseStockDeduction(order.getId()) == 1) {
                order.getItems().forEach(i -> products.returnStock(i.getProductId(), i.getQuantity()));
            }
        } else if ("PAID".equals(order.getPaymentStatus()) || LEFT_THE_SHELF.contains(order.getFulfillmentStatus())) {
            if (orders.claimStockDeduction(order.getId()) == 1) {
                order.getItems().forEach(i -> {
                    if (products.takeStock(i.getProductId(), i.getQuantity()) == 0) {
                        // The money is already taken, so record the oversell instead of failing the payment.
                        LOG.warn("Order {} oversold product {}", order.getOrderCode(), i.getProductSku());
                        products.emptyStock(i.getProductId());
                    }
                });
            }
        }
    }
}
