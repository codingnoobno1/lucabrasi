package com.lucabrasi.backend.repository;

import com.lucabrasi.backend.domain.AdminActivity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AdminActivityRepository extends JpaRepository<AdminActivity, Long> {
    List<AdminActivity> findTop50ByEntityTypeAndEntityRefOrderByCreatedAtDescIdDesc(String entityType, String entityRef);
    List<AdminActivity> findTop30ByEntityTypeOrderByCreatedAtDescIdDesc(String entityType);
    List<AdminActivity> findTop8ByOrderByCreatedAtDescIdDesc();
}
