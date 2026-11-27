package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.BrandPartner;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BrandPartnerRepository extends JpaRepository<BrandPartner, Long> {
    List<BrandPartner> findAllByOrderByCreatedAtDesc();
    List<BrandPartner> findByStatusOrderByBusinessNameAsc(String status);
    Optional<BrandPartner> findByEmailIgnoreCase(String email);
    Optional<BrandPartner> findByPartnerCodeIgnoreCase(String partnerCode);
    long countByStatus(String status);
}
