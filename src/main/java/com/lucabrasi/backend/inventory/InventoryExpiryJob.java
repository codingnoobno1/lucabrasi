package com.lucabrasi.backend.inventory;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.*;
import org.slf4j.LoggerFactory;
@Configuration @EnableScheduling
public class InventoryExpiryJob {
    private final InventoryService inventory;
    public InventoryExpiryJob(InventoryService inventory) {this.inventory=inventory;}
    @Scheduled(fixedDelayString="${app.inventory.expiry-scan-ms:30000}")
    public void expire() {
        for(Long id:inventory.expiredOrders()) try {inventory.expire(id);}
        catch(RuntimeException ex) {LoggerFactory.getLogger(getClass()).warn("Inventory expiry will retry order {}",id);}
    }
}
