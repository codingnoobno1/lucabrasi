package com.lucabrasi.backend.service;

import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.inventory.InventoryService;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Compatibility boundary for fulfilment and both existing payment providers. */
@Service
public class StockService {
    private final InventoryService inventory;
    public StockService(InventoryService inventory) {this.inventory=inventory;}
    @Transactional(propagation=Propagation.MANDATORY)
    public void sync(CustomerOrder order) {inventory.sync(order);}
    @Transactional(propagation=Propagation.MANDATORY)
    public void retry(CustomerOrder order) {
        if(!"PAID".equals(order.getPaymentStatus())||!Set.of("CONFIRMED","QUALITY_CHECKED").contains(order.getFulfillmentStatus()))
            throw new IllegalArgumentException("Only open paid orders can retry stock allocation.");
        inventory.sync(order);
    }
    public void requireDispatchAllocation(CustomerOrder order) {
        if(!"NOT_TRACKED".equals(order.getStockState())&&Set.of("PACKED","SHIPPED","IN_TRANSIT","DELIVERED").contains(order.getFulfillmentStatus())
                &&order.getItems().stream().anyMatch(i->i.getAllocatedQuantity()<i.getQuantity()))
            throw new IllegalArgumentException("Stock was not fully allocated. Reconcile inventory before dispatch.");
    }
}
