package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.PaymentEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentEventRepository extends JpaRepository<PaymentEvent, Long> {
    boolean existsByProviderEventId(String providerEventId);
    java.util.List<PaymentEvent> findByProviderOrderIdOrderByProcessedAtAscIdAsc(String providerOrderId);
}
