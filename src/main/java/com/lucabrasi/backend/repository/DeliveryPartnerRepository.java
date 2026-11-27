package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.DeliveryPartner;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeliveryPartnerRepository extends JpaRepository<DeliveryPartner, Long> {
    List<DeliveryPartner> findAllByOrderByCreatedAtDesc();
    List<DeliveryPartner> findByActiveTrueOrderByFullNameAsc();
    Optional<DeliveryPartner> findByEmailIgnoreCase(String email);
    Optional<DeliveryPartner> findByPartnerCodeIgnoreCase(String partnerCode);
    long countByActiveTrue();
}
