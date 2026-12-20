package com.lucabrasi.backend.store;

import java.util.*;
import org.springframework.data.jpa.repository.*;

public interface StoreListingRepository
    extends
        JpaRepository<StoreListing, Long>,
        JpaSpecificationExecutor<StoreListing>
{
    @Override
    @EntityGraph(
        attributePaths = {
            "store",
            "store.partner",
            "product",
            "product.category",
        }
    )
    org.springframework.data.domain.Page<StoreListing> findAll(
        org.springframework.data.jpa.domain.Specification<StoreListing> specification,
        org.springframework.data.domain.Pageable pageable
    );

    Optional<StoreListing> findByStoreIdAndProductId(
        Long storeId,
        Long productId
    );

    @EntityGraph(
        attributePaths = {
            "store",
            "store.partner",
            "product",
            "product.category",
        }
    )
    List<StoreListing> findByStoreIdOrderByIdAsc(Long storeId);

    @Query(
        "select distinct c from StoreListing l join l.store s join l.product p join p.category c left join s.partner owner where s.slug=:slug and s.status='ACTIVE' and (owner.id is null or owner.status='APPROVED') and l.active=true and p.active=true and c.active=true and ((s.dealType='SHARED_CATALOG' and p.ownerPartnerId is null) or (s.dealType='PARTNER_CATALOG' and p.ownerPartnerId=owner.id)) order by c.displayOrder,c.id"
    )
    List<com.lucabrasi.backend.domain.Category> visibleCategories(
        @org.springframework.data.repository.query.Param("slug") String slug
    );
}
