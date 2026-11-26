package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.Product;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductRepository extends JpaRepository<Product, Long> {
    List<Product> findAllByOrderByFeaturedDescIdAsc();
    List<Product> findByActiveTrueOrderByFeaturedDescIdAsc();
    Optional<Product> findBySlugIgnoreCase(String slug);
    Optional<Product> findBySkuCodeIgnoreCase(String skuCode);
    List<Product> findByCategoryIdAndActiveTrueOrderByIdAsc(Long categoryId);
    List<Product> findByStockQuantityLessThanEqualOrderByStockQuantityAsc(int threshold);
}
