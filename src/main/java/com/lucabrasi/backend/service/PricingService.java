package com.lucabrasi.backend.service;

import com.lucabrasi.backend.domain.PriceAuditLog;
import com.lucabrasi.backend.domain.Product;
import com.lucabrasi.backend.repository.PriceAuditLogRepository;
import com.lucabrasi.backend.repository.ProductRepository;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PricingService {

    private final ProductRepository productRepository;
    private final PriceAuditLogRepository auditLogRepository;

    public PricingService(ProductRepository productRepository, PriceAuditLogRepository auditLogRepository) {
        this.productRepository = productRepository;
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional
    public Product updateProductPricing(Long productId, int newMrp, int newPrice, String newOfferTitle, String actor, String reason) {
        if (newMrp <= 0 || newPrice <= 0 || newPrice > newMrp) {
            throw new IllegalArgumentException("Invalid pricing: selling price must be > 0 and <= MRP.");
        }
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Product not found: " + productId));

        String cleanOffer = (newOfferTitle == null || newOfferTitle.isBlank()) ? product.getOfferTitle() : newOfferTitle.trim();

        PriceAuditLog log = new PriceAuditLog();
        log.setProductId(product.getId());
        log.setProductSku(product.getSkuCode());
        log.setActor(actor);
        log.setOldMrp(product.getMrp());
        log.setNewMrp(newMrp);
        log.setOldPrice(product.getPrice());
        log.setNewPrice(newPrice);
        log.setOldOffer(product.getOfferTitle());
        log.setNewOffer(cleanOffer);
        log.setReason(reason != null && !reason.isBlank() ? reason : "Manual admin pricing update");
        auditLogRepository.save(log);

        product.setMrp(newMrp);
        product.setPrice(newPrice);
        product.setOfferTitle(cleanOffer);
        return productRepository.save(product);
    }

    @Transactional
    public int applyDailyBulkDiscount(Long categoryId, int discountPercent, String offerTitle, String actor) {
        if (discountPercent < 0 || discountPercent > 75) {
            throw new IllegalArgumentException("Bulk discount percentage must be between 0% and 75%.");
        }
        List<Product> targets = categoryId != null
                ? productRepository.findByCategoryIdAndActiveTrueOrderByIdAsc(categoryId)
                : productRepository.findByActiveTrueOrderByFeaturedDescIdAsc();

        int updated = 0;
        for (Product product : targets) {
            int computedPrice = Math.max(1, (int) Math.round(product.getMrp() * (100.0 - discountPercent) / 100.0));
            updateProductPricing(
                    product.getId(),
                    product.getMrp(),
                    computedPrice,
                    offerTitle,
                    actor,
                    "Daily bulk campaign: " + discountPercent + "% off (" + offerTitle + ")"
            );
            updated++;
        }
        return updated;
    }

    @Transactional(readOnly = true)
    public List<PriceAuditLog> recentAuditLogs() {
        return auditLogRepository.findTop30ByOrderByCreatedAtDesc();
    }
}
