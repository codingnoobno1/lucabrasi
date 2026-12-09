package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.ProductReview;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface ProductReviewRepository extends JpaRepository<ProductReview, Long> {
    List<ProductReview> findByProductIdAndApprovedTrueOrderByCreatedAtDesc(Long productId);

    @EntityGraph(attributePaths = "product")
    List<ProductReview> findAllByOrderByCreatedAtDesc();

    @EntityGraph(attributePaths = "product")
    Page<ProductReview> findAllByOrderByCreatedAtDesc(Pageable pageable);

    long countByApprovedFalse();
}
