package com.lucabrasi.backend.service;

import com.lucabrasi.backend.api.dto.StorefrontDtos;
import com.lucabrasi.backend.domain.Enquiry;
import com.lucabrasi.backend.repository.EnquiryRepository;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EnquiryService {

    private final EnquiryRepository repository;

    public EnquiryService(EnquiryRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public Enquiry create(StorefrontDtos.CreateEnquiryRequest req) {
        Enquiry e = new Enquiry();
        e.setEnquiryType(req.enquiryType() != null && !req.enquiryType().isBlank()
                ? req.enquiryType().trim().toUpperCase(Locale.ROOT)
                : "CONTACT");
        e.setName(req.name().trim());
        e.setEmail(req.email().trim());
        e.setPhone(req.phone().trim());
        e.setCompany(req.company() != null ? req.company().trim() : null);
        e.setLocation(req.location() != null ? req.location().trim() : null);
        e.setInterest(req.interest() != null ? req.interest().trim() : null);
        e.setInvestmentTier(req.investmentTier() != null ? req.investmentTier().trim() : null);
        e.setMessage(req.message().trim());
        e.setStatus("NEW");
        return repository.save(e);
    }

    @Transactional(readOnly = true)
    public List<Enquiry> listForAdmin(String typeFilter) {
        if (typeFilter != null && !typeFilter.isBlank() && !"ALL".equalsIgnoreCase(typeFilter)) {
            return repository.findByEnquiryTypeIgnoreCaseOrderByCreatedAtDesc(typeFilter.trim());
        }
        return repository.findAllByOrderByCreatedAtDesc();
    }

    @Transactional
    public Enquiry updateStatus(Long id, String status, String internalNotes) {
        Enquiry e = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Enquiry not found: " + id));
        e.setStatus(status.trim().toUpperCase(Locale.ROOT));
        e.setInternalNotes(internalNotes);
        return repository.save(e);
    }
}
