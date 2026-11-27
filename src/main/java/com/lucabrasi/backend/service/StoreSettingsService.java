package com.lucabrasi.backend.service;

import com.lucabrasi.backend.domain.StoreSettings;
import com.lucabrasi.backend.repository.StoreSettingsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StoreSettingsService {

    private final StoreSettingsRepository repository;

    public StoreSettingsService(StoreSettingsRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public StoreSettings get() {
        return repository.findById(1L).orElseGet(StoreSettings::new);
    }

    @Transactional
    public StoreSettings update(StoreSettings updated) {
        StoreSettings current = repository.findById(1L).orElseGet(() -> {
            StoreSettings s = new StoreSettings();
            s.setId(1L);
            return s;
        });
        current.setBrandName(updated.getBrandName());
        current.setAddress(updated.getAddress());
        current.setEmail(updated.getEmail());
        current.setWhatsappNumber(updated.getWhatsappNumber());
        current.setSupportPhone(updated.getSupportPhone());
        current.setSupportHours(updated.getSupportHours());
        current.setActiveThemeId(updated.getActiveThemeId());
        current.setFreeDeliveryThreshold(Math.max(0, updated.getFreeDeliveryThreshold()));
        current.setFlatDeliveryFee(Math.max(0, updated.getFlatDeliveryFee()));
        current.setDefaultOfferTitle(updated.getDefaultOfferTitle());
        current.setInstagramUrl(updated.getInstagramUrl());
        current.setFacebookUrl(updated.getFacebookUrl());
        current.setLinkedinUrl(updated.getLinkedinUrl());
        current.setOwnerName(updated.getOwnerName());
        current.setOwnerTitle(updated.getOwnerTitle());
        current.setOwnerDescription(updated.getOwnerDescription());
        current.setOwnerPhotoUrl(updated.getOwnerPhotoUrl());
        return repository.save(current);
    }
}
