package com.example.marketplace_backend.trade;

import java.time.Instant;
import java.util.*;
import com.example.marketplace_backend.auth.CurrentUser;
import com.example.marketplace_backend.common.BusinessException;
import com.example.marketplace_backend.product.Product;
import com.example.marketplace_backend.user.User;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Trade-side transitions shared with ProductService, without a service dependency cycle.
 * Callers MUST first acquire the product's PESSIMISTIC_WRITE lock in the same transaction.
 * This component never changes product state or creates a separate transaction.
 */
@Service
@Transactional(propagation=Propagation.MANDATORY)
public class TradeLifecycleService {
    private final TradeRepository trades;
    private final TradeStatusHistoryRepository histories;
    private final CurrentUser current;
    public TradeLifecycleService(TradeRepository trades,TradeStatusHistoryRepository histories,CurrentUser current){
        this.trades=trades;this.histories=histories;this.current=current;
    }

    public void closeForBlockedProduct(Product locked,String reason){
        if(current.get().getRole()!=User.Role.ADMIN)throw new BusinessException(HttpStatus.FORBIDDEN,"仅管理员可协调违规交易关闭");
        if(reason==null||reason.isBlank()||reason.length()>255)throw new BusinessException(HttpStatus.BAD_REQUEST,"关闭原因须为 1～255 字");
        if(locked.status!=Product.Status.BLOCKED)throw conflict("只能协调已经标记违规的商品");
        var active=trades.activeForProduct(locked.id);
        var accepted=active.stream().filter(t->t.status==Trade.Status.ACCEPTED).toList();
        if(locked.reservedTradeId==null?!accepted.isEmpty():accepted.size()!=1||!locked.reservedTradeId.equals(accepted.get(0).id))
            throw conflict("商品占用与有效交易不一致，请人工核查");
        for(Trade t:active)transition(t,Trade.Status.CANCELLED,Trade.Reason.PRODUCT_BLOCKED,reason.strip(),current.id());
        // Round 5 notification integration: publish immutable closure IDs here and handle AFTER_COMMIT.
        // No notifications or asynchronous writes are implemented in round 3.
    }

    public void closePendingForSeller(Long productId,String reason){
        var active=trades.activeForProduct(productId);
        if(active.stream().anyMatch(t->t.status==Trade.Status.ACCEPTED))throw conflict("已接受交易必须先按交易规则处理");
        for(Trade t:active)transition(t,Trade.Status.CANCELLED,Trade.Reason.CANCELLED_BY_SELLER,reason,current.id());
    }

    public void transition(Trade t,Trade.Status next,Trade.Reason code,String reason,Long actor){
        Trade.Status from=t.status;
        boolean allowed=from==Trade.Status.PENDING&&Set.of(Trade.Status.ACCEPTED,Trade.Status.REJECTED,Trade.Status.CANCELLED).contains(next)
                ||from==Trade.Status.ACCEPTED&&Set.of(Trade.Status.CANCELLED,Trade.Status.COMPLETED).contains(next);
        if(!allowed)throw conflict("不允许的交易状态转换");
        t.status=next;t.reasonCode=code;t.reason=reason;t.updatedAt=Instant.now();
        if(next==Trade.Status.ACCEPTED)t.acceptedAt=t.updatedAt;
        if(next==Trade.Status.COMPLETED)t.completedAt=t.updatedAt;
        if(Set.of(Trade.Status.REJECTED,Trade.Status.CANCELLED,Trade.Status.COMPLETED).contains(next))t.endedAt=t.updatedAt;
        histories.saveAndFlush(new TradeStatusHistory(t,from,actor));
    }
    private static BusinessException conflict(String text){return new BusinessException(HttpStatus.CONFLICT,text);}
}
