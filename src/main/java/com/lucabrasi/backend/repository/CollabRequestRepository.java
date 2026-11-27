package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.CollabRequest;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CollabRequestRepository extends JpaRepository<CollabRequest, Long> {
    List<CollabRequest> findAllByOrderByCreatedAtDesc();
    List<CollabRequest> findByEmailIgnoreCaseOrderByCreatedAtDesc(String email);
    Optional<CollabRequest> findByRequestCodeIgnoreCase(String requestCode);
    long countByStatus(String status);
}
