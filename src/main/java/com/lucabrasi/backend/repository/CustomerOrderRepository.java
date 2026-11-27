package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.CustomerOrder;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface CustomerOrderRepository extends JpaRepository<CustomerOrder, Long> {
    List<CustomerOrder> findAllByOrderByCreatedAtDesc();
    List<CustomerOrder> findTop8ByOrderByCreatedAtDesc();
    Optional<CustomerOrder> findByOrderCodeIgnoreCase(String orderCode);
    Optional<CustomerOrder> findByIdempotencyKey(String idempotencyKey);
    Optional<CustomerOrder> findByRazorpayOrderId(String razorpayOrderId);

    @Query("SELECT COALESCE(SUM(o.totalPaise), 0) FROM CustomerOrder o WHERE o.paymentStatus = 'PAID'")
    long sumPaidRevenuePaise();

    long countByPaymentStatus(String paymentStatus);
    long countByAcceptanceStatus(String acceptanceStatus);
    List<CustomerOrder> findByAssignedBrandPartnerIdOrderByCreatedAtDesc(Long brandPartnerId);
    List<CustomerOrder> findByAssignedDeliveryPartnerIdOrderByCreatedAtDesc(Long deliveryPartnerId);
}
