package com.example.marketplace_backend.admin;

import com.example.marketplace_backend.common.*;
import com.example.marketplace_backend.trade.*;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/trades")
public class AdminTradeController {
    private final TradeService trades;
    public AdminTradeController(TradeService trades){this.trades=trades;}
    @GetMapping
    public ApiResponse<PageResponse<TradeService.View>> list(
            @RequestParam(required=false) Trade.Status status,
            @RequestParam(required=false) @Positive Long tradeId,
            @RequestParam(required=false) @Positive Long productId,
            @RequestParam(required=false) @Positive Long buyerId,
            @RequestParam(required=false) @Positive Long sellerId,
            @RequestParam(defaultValue="") @Size(max=100) String keyword,
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){
        return ApiResponse.ok(trades.adminList(status,tradeId,productId,buyerId,sellerId,keyword,page,size));
    }
    @GetMapping("/{id}")
    public ApiResponse<TradeService.Detail> detail(@PathVariable @Positive Long id){return ApiResponse.ok(trades.adminDetail(id));}
}
