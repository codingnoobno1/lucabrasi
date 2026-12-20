package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.MessageLog;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MessageLogRepository extends JpaRepository<MessageLog, Long> {
    List<MessageLog> findTop20ByOrderByCreatedAtDescIdDesc();
    long countByStatusAndCreatedAtAfter(String status, Instant after);
}
