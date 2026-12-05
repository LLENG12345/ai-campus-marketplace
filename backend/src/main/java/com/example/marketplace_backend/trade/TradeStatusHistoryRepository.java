package com.example.marketplace_backend.trade;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
public interface TradeStatusHistoryRepository extends JpaRepository<TradeStatusHistory,Long> {
    List<TradeStatusHistory> findByTradeIdOrderByIdAsc(Long tradeId);
}
