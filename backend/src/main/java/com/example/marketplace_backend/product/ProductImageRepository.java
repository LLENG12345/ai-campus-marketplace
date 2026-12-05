package com.example.marketplace_backend.product;
import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;
public interface ProductImageRepository extends JpaRepository<ProductImage,Long> {
    List<ProductImage> findByProductIdOrderBySortOrderAsc(Long id);
    List<ProductImage> findByProductIdInOrderByProductIdAscSortOrderAscIdAsc(Collection<Long> ids);
    Optional<ProductImage> findByFileId(Long id);
    void deleteByProductId(Long id);
}
