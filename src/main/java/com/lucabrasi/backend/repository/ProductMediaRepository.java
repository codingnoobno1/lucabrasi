package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.ProductMedia;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductMediaRepository extends JpaRepository<ProductMedia, Long> {
    List<ProductMedia> findByProductIdOrderBySortOrderAscIdAsc(Long productId);
    List<ProductMedia> findByProductIdInOrderBySortOrderAscIdAsc(List<Long> productIds);
}
