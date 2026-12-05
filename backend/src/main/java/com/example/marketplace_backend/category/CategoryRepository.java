package com.example.marketplace_backend.category;

import java.util.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface CategoryRepository extends JpaRepository<Category, Long> {
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select c from Category c where c.id = :id")
    Optional<Category> findForShare(@Param("id") Long id);

    List<Category> findAllByOrderBySortOrderAscIdAsc();
    List<Category> findByEnabledTrueOrderBySortOrderAscIdAsc();
    boolean existsByNameIgnoreCaseAndIdNot(String name, Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Category c where c.id = :id")
    Optional<Category> lock(@Param("id") Long id);
}
