package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.ProductReview;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductReviewRepository extends JpaRepository<ProductReview, Long> {
    List<ProductReview> findByProductIdAndApprovedTrueOrderByCreatedAtDesc(Long productId);

    @EntityGraph(attributePaths = "product")
    List<ProductReview> findAllByOrderByCreatedAtDesc();

    long countByApprovedFalse();
}
