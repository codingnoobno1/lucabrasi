package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.RefundPolicy;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RefundPolicyRepository extends JpaRepository<RefundPolicy, Long> {
    List<RefundPolicy> findAllByOrderByActiveDescPolicyCodeAsc();
    List<RefundPolicy> findByActiveTrueOrderByPolicyCodeAsc();
    Optional<RefundPolicy> findByPolicyCodeIgnoreCase(String policyCode);
}
