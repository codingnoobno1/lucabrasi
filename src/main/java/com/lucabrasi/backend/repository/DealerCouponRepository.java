package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.DealerCoupon;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DealerCouponRepository extends JpaRepository<DealerCoupon, Long> {
    List<DealerCoupon> findAllByOrderByIdAsc();
    Optional<DealerCoupon> findByCodeIgnoreCase(String code);
    long countByActiveTrue();
}
