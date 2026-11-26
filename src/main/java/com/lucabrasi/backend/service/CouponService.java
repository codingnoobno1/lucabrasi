package com.lucabrasi.backend.service;

import com.lucabrasi.backend.domain.DealerCoupon;
import com.lucabrasi.backend.repository.DealerCouponRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CouponService {

    private final DealerCouponRepository repository;

    public CouponService(DealerCouponRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<DealerCoupon> listAll() {
        return repository.findAllByOrderByIdAsc();
    }

    @Transactional(readOnly = true)
    public ValidationResult validate(String rawCode, int subtotalRupees) {
        if (rawCode == null || rawCode.isBlank()) {
            return ValidationResult.invalid("Enter a dealer coupon code.");
        }
        String normalized = rawCode.trim().toUpperCase(Locale.ROOT);
        DealerCoupon coupon = repository.findByCodeIgnoreCase(normalized).orElse(null);
        if (coupon == null) {
            return ValidationResult.invalid("Coupon code '" + normalized + "' was not found.");
        }
        if (!Boolean.TRUE.equals(coupon.getActive())) {
            return ValidationResult.invalid("Coupon '" + coupon.getCode() + "' is not active yet.");
        }
        LocalDate today = LocalDate.now();
        if (coupon.getValidFrom() != null && today.isBefore(coupon.getValidFrom())) {
            return ValidationResult.invalid("Coupon '" + coupon.getCode() + "' is not valid yet.");
        }
        if (coupon.getValidUntil() != null && today.isAfter(coupon.getValidUntil())) {
            return ValidationResult.invalid("Coupon '" + coupon.getCode() + "' has expired.");
        }
        if (coupon.getMaxUses() != null && coupon.getUsageCount() >= coupon.getMaxUses()) {
            return ValidationResult.invalid("Coupon '" + coupon.getCode() + "' has reached its usage limit.");
        }
        if (subtotalRupees < coupon.getMinOrderAmount()) {
            return ValidationResult.invalid("Minimum order of ₹" + coupon.getMinOrderAmount() + " required for this coupon.");
        }

        int discountRupees = (int) Math.round(subtotalRupees * (coupon.getDiscountPercent() / 100.0));
        return new ValidationResult(
                true,
                coupon.getCode(),
                coupon.getDealerName(),
                coupon.getDiscountPercent(),
                discountRupees,
                "Applied " + coupon.getCode() + " (" + coupon.getDiscountPercent() + "% dealer discount)."
        );
    }

    @Transactional
    public DealerCoupon updateCoupon(
            Long id,
            String dealerName,
            String dealerPhone,
            int discountPercent,
            int minOrderAmount,
            Integer maxUses,
            LocalDate validFrom,
            LocalDate validUntil,
            boolean active,
            String actor) {
        if (discountPercent < 1 || discountPercent > 60) {
            throw new IllegalArgumentException("Coupon discount must be between 1% and 60%.");
        }
        DealerCoupon coupon = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Dealer coupon not found: " + id));
        coupon.setDealerName(dealerName == null || dealerName.isBlank() ? "Unassigned" : dealerName.trim());
        coupon.setDealerPhone(dealerPhone != null ? dealerPhone.trim() : null);
        coupon.setDiscountPercent(discountPercent);
        coupon.setMinOrderAmount(Math.max(0, minOrderAmount));
        coupon.setMaxUses(maxUses != null && maxUses > 0 ? maxUses : null);
        coupon.setValidFrom(validFrom);
        coupon.setValidUntil(validUntil);
        coupon.setActive(active);
        coupon.setUpdatedBy(actor);
        return repository.save(coupon);
    }

    @Transactional
    public DealerCoupon createCoupon(String code, String dealerName, int discountPercent, int minOrderAmount, boolean active, String actor) {
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        if (repository.findByCodeIgnoreCase(normalized).isPresent()) {
            throw new IllegalArgumentException("Coupon code already exists: " + normalized);
        }
        DealerCoupon c = new DealerCoupon();
        c.setCode(normalized);
        c.setDealerName(dealerName == null || dealerName.isBlank() ? "Unassigned" : dealerName.trim());
        c.setDiscountPercent(Math.max(1, Math.min(60, discountPercent)));
        c.setMinOrderAmount(Math.max(0, minOrderAmount));
        c.setActive(active);
        c.setUpdatedBy(actor);
        return repository.save(c);
    }

    @Transactional
    public void incrementUsage(String code) {
        if (code == null || code.isBlank()) return;
        repository.findByCodeIgnoreCase(code.trim()).ifPresent(c -> {
            c.setUsageCount(c.getUsageCount() + 1);
            repository.save(c);
        });
    }

    public record ValidationResult(
            boolean valid,
            String code,
            String dealerName,
            int discountPercent,
            int discountAmountRupees,
            String message) {
        public static ValidationResult invalid(String message) {
            return new ValidationResult(false, "", "", 0, 0, message);
        }
    }
}
