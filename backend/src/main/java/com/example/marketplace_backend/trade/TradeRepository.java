package com.example.marketplace_backend.trade;

import java.util.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface TradeRepository extends JpaRepository<Trade, Long>, JpaSpecificationExecutor<Trade> {
    long countByStatus(Trade.Status status);
    boolean existsByProductIdAndBuyerIdAndStatusIn(Long productId, Long buyerId, Collection<Trade.Status> statuses);

    interface Identity { Long getProductId(); Long getBuyerId(); Long getSellerId(); }

    // Only immutable routing/ownership scalars are read before the product lock, never a managed stale Trade.
    @Query("select t.productId as productId, t.buyerId as buyerId, t.sellerId as sellerId from Trade t where t.id = :id")
    Optional<Identity> identity(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Trade t where t.id = :id")
    Optional<Trade> lock(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select t from Trade t where t.id = :id")
    Optional<Trade> lockShared(@Param("id") Long id);

    // Plain non-locking read: TradeService.apply only runs locking reads before this lookup,
    // so MySQL REPEATABLE READ creates a fresh snapshot after products.lock(productId) without gap-locking trades.
    @Query("select t from Trade t where t.productId = :product and t.buyerId = :buyer and t.status in ('PENDING', 'ACCEPTED') order by t.id")
    List<Trade> activeForBuyer(@Param("product") Long product, @Param("buyer") Long buyer);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Trade t where t.productId = :product and t.status = 'PENDING' and t.id <> :chosen order by t.id")
    List<Trade> otherPending(@Param("product") Long product, @Param("chosen") Long chosen);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Trade t where t.productId = :product and t.status in ('PENDING', 'ACCEPTED') order by t.id")
    List<Trade> activeForProduct(@Param("product") Long product);
}
