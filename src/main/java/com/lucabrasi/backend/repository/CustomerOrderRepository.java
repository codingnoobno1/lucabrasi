package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.CustomerOrder;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface CustomerOrderRepository extends JpaRepository<CustomerOrder, Long>, JpaSpecificationExecutor<CustomerOrder> {
    List<CustomerOrder> findAllByOrderByCreatedAtDesc();
    Page<CustomerOrder> findAllByOrderByCreatedAtDesc(Pageable pageable);
    List<CustomerOrder> findTop8ByOrderByCreatedAtDesc();
    Optional<CustomerOrder> findByOrderCodeIgnoreCase(String orderCode);
    Optional<CustomerOrder> findByIdempotencyKey(String idempotencyKey);
    Optional<CustomerOrder> findByRazorpayOrderId(String razorpayOrderId);
    Optional<CustomerOrder> findByPaymentProviderAndProviderOrderId(String paymentProvider, String providerOrderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CustomerOrder o where o.id = :id")
    Optional<CustomerOrder> findForPaymentUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CustomerOrder o where o.razorpayOrderId = :providerOrderId")
    Optional<CustomerOrder> findByRazorpayOrderIdForUpdate(@Param("providerOrderId") String providerOrderId);

    @Modifying(flushAutomatically = true)
    @Query("update CustomerOrder o set o.stockState = 'DEDUCTED' where o.id = :id and o.stockState = 'PENDING'")
    int claimStockDeduction(@Param("id") Long id);

    @Modifying(flushAutomatically = true)
    @Query("update CustomerOrder o set o.stockState = 'PENDING' where o.id = :id and o.stockState = 'DEDUCTED'")
    int releaseStockDeduction(@Param("id") Long id);

    @Query("SELECT COALESCE(SUM(o.totalPaise), 0) FROM CustomerOrder o WHERE o.paymentStatus = 'PAID'")
    long sumPaidRevenuePaise();

    long countByPaymentStatus(String paymentStatus);
    interface FulfillmentCount {
        String getStatus();
        long getTotal();
    }

    @Query("select o.fulfillmentStatus as status, count(o) as total from CustomerOrder o group by o.fulfillmentStatus")
    List<FulfillmentCount> countFulfillmentStages();
    long countByAcceptanceStatus(String acceptanceStatus);
    List<CustomerOrder> findByAssignedBrandPartnerIdOrderByCreatedAtDesc(Long brandPartnerId);
    List<CustomerOrder> findByAssignedDeliveryPartnerIdOrderByCreatedAtDesc(Long deliveryPartnerId);
}
