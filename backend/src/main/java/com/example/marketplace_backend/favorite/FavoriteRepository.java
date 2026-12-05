package com.example.marketplace_backend.favorite;

import java.util.Optional;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface FavoriteRepository extends JpaRepository<Favorite,Long> {
    @Query("select f.productId from Favorite f where f.userId=:userId and f.productId in :ids")
    java.util.List<Long> productIds(@Param("userId") Long userId,@Param("ids") java.util.Collection<Long> ids);
    boolean existsByUserIdAndProductId(Long userId,Long productId);
    // Plain non-locking read: lockForFavorite only runs locking reads before this lookup,
    // so MySQL REPEATABLE READ creates a fresh snapshot after users(me) [X] without gap-locking uk_favorites_user_product.
    Optional<Favorite> findByUserIdAndProductId(Long userId,Long productId);
    Page<Favorite> findByUserId(Long userId,Pageable pageable);
}
