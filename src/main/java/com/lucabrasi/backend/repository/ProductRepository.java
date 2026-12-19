package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.Product;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<Product, Long> {
    List<Product> findAllByOrderByFeaturedDescIdAsc();
    List<Product> findByActiveTrueOrderByFeaturedDescIdAsc();
    Optional<Product> findBySlugIgnoreCase(String slug);
    Optional<Product> findBySkuCodeIgnoreCase(String skuCode);
    List<Product> findByCategoryIdAndActiveTrueOrderByIdAsc(Long categoryId);
    List<Product> findByStockQuantityLessThanEqualOrderByStockQuantityAsc(int threshold);

    @Modifying(flushAutomatically = true)
    @Query("update Product p set p.stockQuantity = p.stockQuantity - :quantity where p.id = :id and p.stockQuantity >= :quantity")
    int takeStock(@Param("id") Long id, @Param("quantity") int quantity);

    @Modifying(flushAutomatically = true)
    @Query("update Product p set p.stockQuantity = 0 where p.id = :id")
    int emptyStock(@Param("id") Long id);

    @Modifying(flushAutomatically = true)
    @Query("update Product p set p.stockQuantity = p.stockQuantity + :quantity where p.id = :id")
    int returnStock(@Param("id") Long id, @Param("quantity") int quantity);
}
