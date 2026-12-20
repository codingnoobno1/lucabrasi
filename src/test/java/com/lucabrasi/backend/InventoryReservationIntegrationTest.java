package com.lucabrasi.backend;

import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.customer.CustomerMailService;
import com.lucabrasi.backend.domain.CustomerOrder;
import com.lucabrasi.backend.inventory.InventoryService;
import com.lucabrasi.backend.repository.*;
import com.lucabrasi.backend.service.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@SpringBootTest @ActiveProfiles("test")
@TestExecutionListeners(listeners=InventoryFixtureListener.class,mergeMode=TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
class InventoryReservationIntegrationTest {
    @Autowired OrderService orders;
    @Autowired PartnerOperationsService partners;
    @Autowired InventoryService inventory;
    @Autowired JdbcTemplate jdbc;
    @Autowired CustomerOrderRepository orderRepo;
    @MockitoBean CustomerMailService mail;
    @MockitoBean RazorpayGatewayService gateway;
    final String slug="bravura-oxford-oxblood";
    @BeforeEach void stock() {InventoryFixtureListener.stock(jdbc,slug,1);when(gateway.isConfigured()).thenReturn(false);}
    StorefrontDtos.CreateOrderRequest request(String colour) {
        return new StorefrontDtos.CreateOrderRequest("Inventory Buyer","buyer@example.test","9811000000","1 Test Road","Yamuna Nagar","Haryana","135001","UPI",null,UUID.randomUUID().toString(),List.of(new StorefrontDtos.OrderItemRequest(slug,"9",colour,1)),null);
    }
    CustomerOrder checkout() {var response=orders.createOrder(request("Oxblood"));return orderRepo.findByOrderCodeIgnoreCase(response.orderCode()).orElseThrow();}
    InventoryService.Variant variant() {return inventory.variants(jdbc.queryForObject("SELECT id FROM products WHERE slug=?",Long.class,slug)).stream().filter(v->v.size().equals("9")&&v.colour().equals("Oxblood")).findFirst().orElseThrow();}
    void expire(CustomerOrder order) {
        Timestamp past=Timestamp.from(Instant.now().minusSeconds(2));
        jdbc.update("UPDATE customer_orders SET reservation_expires_at=? WHERE id=?",past,order.getId());
        jdbc.update("UPDATE inventory_reservations SET expires_at=? WHERE order_id=?",past,order.getId());inventory.expire(order.getId());
    }
    @Test void parallelBuyersCannotReserveTheSameLastUnit() throws Exception {
        CountDownLatch start=new CountDownLatch(1);
        try(var executor=Executors.newFixedThreadPool(2)) {
            Callable<Boolean> buyer=()->{start.await();try {checkout();return true;}catch(IllegalArgumentException rejected){return false;}};
            var first=executor.submit(buyer);var second=executor.submit(buyer);start.countDown();
            assertEquals(1,(first.get()?1:0)+(second.get()?1:0));
        }
        assertEquals(1,variant().onHand());assertEquals(1,variant().reserved());assertEquals(0,variant().available());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_reservations WHERE state='HELD'",Integer.class));
    }
    @Test void repeatedPaymentAndCancellationConsumeAndReleaseExactlyOnce() {
        var order=checkout();orders.updateFulfillment(order.getId(),"PAID","CONFIRMED",null,null,null);orders.updateFulfillment(order.getId(),"PAID","CONFIRMED",null,null,null);
        assertEquals(0,variant().onHand());assertEquals(0,variant().reserved());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_movements WHERE order_id=? AND operation='CONSUME'",Integer.class,order.getId()));
        partners.rejectOrder(order.getId(),"admin","Cancelled before dispatch");partners.rejectOrder(order.getId(),"admin","Repeated cancel");
        assertEquals(1,variant().onHand());assertEquals(0,variant().reserved());
    }
    @Test void expiredHoldsReleaseAndAnIdempotentRetryRenewsThem() {
        var req=request("Oxblood");var response=orders.createOrder(req);var order=orderRepo.findByOrderCodeIgnoreCase(response.orderCode()).orElseThrow();
        expire(order);inventory.expire(order.getId());assertEquals(1,variant().available());
        assertEquals(response.orderCode(),orders.createOrder(req).orderCode());assertEquals(1,variant().reserved());
    }
    @Test void latePaymentReacquiresOnlyWhenStockStillExists() {
        var late=checkout();expire(late);var winner=checkout();orders.updateFulfillment(winner.getId(),"PAID","CONFIRMED",null,null,null);
        orders.updateFulfillment(late.getId(),"PAID","CONFIRMED",null,null,null);
        assertEquals("PAID",orders.getOrder(late.getId()).getPaymentStatus());assertEquals("RECOVERY_REQUIRED",orders.getOrder(late.getId()).getInventoryState());
        assertEquals(0,variant().onHand());assertEquals(0,variant().reserved());
        assertThrows(IllegalArgumentException.class,()->orders.updateFulfillment(late.getId(),null,"SHIPPED",null,null,null));
        var v=variant();inventory.count(v.productId(),v.id(),v.sku(),v.size(),v.colour(),1,true,v.version(),"admin","Received one replacement unit");
        assertFalse(orders.retryStock(late.getId()).hasStockShortage());assertEquals(0,variant().onHand());
    }
    @Test void stocktakeCannotOverwriteAConcurrentHold() {
        var old=variant();checkout();
        assertThrows(IllegalArgumentException.class,()->inventory.count(old.productId(),old.id(),old.sku(),old.size(),old.colour(),0,true,old.version(),"admin","Stale stocktake"));
        var current=variant();assertThrows(IllegalArgumentException.class,()->inventory.count(current.productId(),current.id(),current.sku(),current.size(),current.colour(),0,true,current.version(),"admin","Cannot remove held units"));
        assertEquals(1,variant().reserved());
    }
    @Test void providerFailureRunsOutsideDatabaseTransactionAndReleasesTheHold() {
        when(gateway.isConfigured()).thenReturn(true);
        when(gateway.createOrder(anyLong(),anyString(),anyMap())).thenAnswer(call->{
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive(),"Provider network I/O must not hold database locks");
            jdbc.queryForObject("SELECT id FROM products WHERE slug=? FOR UPDATE NOWAIT",Long.class,slug);
            throw new IllegalStateException("Simulated provider timeout");
        });
        var req=request("Oxblood");assertThrows(IllegalStateException.class,()->orders.createOrder(req));
        var saved=orderRepo.findByIdempotencyKey(req.idempotencyKey()).orElseThrow();assertEquals("FAILED",saved.getPaymentInitState());assertEquals("RELEASED",saved.getInventoryState());assertEquals(1,variant().available());
    }
    @Test void syntheticInventoryCannotCreateAPayableOrder() {
        jdbc.update("UPDATE products SET demo=TRUE,inventory_status='SYNTHETIC' WHERE slug=?",slug);
        try {assertThrows(IllegalArgumentException.class,this::checkout);assertEquals(0,variant().reserved());verify(gateway,never()).createOrder(anyLong(),anyString(),anyMap());}
        finally {jdbc.update("UPDATE products SET demo=FALSE,inventory_status='VERIFIED' WHERE slug=?",slug);}
    }
}
