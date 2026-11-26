package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.PriceAuditLog;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PriceAuditLogRepository extends JpaRepository<PriceAuditLog, Long> {
    List<PriceAuditLog> findTop30ByOrderByCreatedAtDesc();
}
