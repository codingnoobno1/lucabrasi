package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.RefundRequest;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RefundRequestRepository extends JpaRepository<RefundRequest, Long> {
    List<RefundRequest> findAllByOrderByCreatedAtDesc();
    List<RefundRequest> findByOrderIdOrderByCreatedAtDesc(Long orderId);
    Optional<RefundRequest> findByRefundCodeIgnoreCase(String refundCode);
    long countByStatus(String status);
}
