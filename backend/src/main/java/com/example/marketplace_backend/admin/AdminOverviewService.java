package com.example.marketplace_backend.admin;

import com.example.marketplace_backend.auth.CurrentUser;
import com.example.marketplace_backend.common.BusinessException;
import com.example.marketplace_backend.product.ProductRepository;
import com.example.marketplace_backend.trade.*;
import com.example.marketplace_backend.user.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class AdminOverviewService {
    private final UserRepository users;private final ProductRepository products;
    private final TradeRepository trades;private final CurrentUser current;
    public AdminOverviewService(UserRepository users,ProductRepository products,TradeRepository trades,CurrentUser current){
        this.users=users;this.products=products;this.trades=trades;this.current=current;
    }
    public record Overview(long userCount,long productCount,long completedTradeCount){}
    // Three counts use one database snapshot on both supported engines.
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Overview get(){
        if(current.get().getRole()!=User.Role.ADMIN)throw new BusinessException(HttpStatus.FORBIDDEN,"仅管理员可查看统计概览");
        return new Overview(users.count(),products.count(),trades.countByStatus(Trade.Status.COMPLETED));
    }
}
