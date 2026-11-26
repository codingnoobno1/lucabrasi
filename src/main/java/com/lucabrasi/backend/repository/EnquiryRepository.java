package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.Enquiry;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EnquiryRepository extends JpaRepository<Enquiry, Long> {
    List<Enquiry> findAllByOrderByCreatedAtDesc();
    List<Enquiry> findByEnquiryTypeIgnoreCaseOrderByCreatedAtDesc(String enquiryType);
    long countByStatus(String status);
}
