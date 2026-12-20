package com.lucabrasi.backend.store;

import java.util.Optional;
import org.springframework.data.jpa.repository.*;

public interface StoreRepository
    extends JpaRepository<Store, Long>, JpaSpecificationExecutor<Store>
{
    @Override
    @EntityGraph(attributePaths = "partner")
    java.util.List<Store> findAll(org.springframework.data.domain.Sort sort);

    @Override
    @EntityGraph(attributePaths = "partner")
    Optional<Store> findById(Long id);

    Optional<Store> findBySlugIgnoreCase(String slug);

    @Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Store s where s.id=:id")
    Optional<Store> findLockedById(
        @org.springframework.data.repository.query.Param("id") Long id
    );
}
