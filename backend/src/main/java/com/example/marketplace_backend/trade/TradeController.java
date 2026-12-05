package com.example.marketplace_backend.trade;

import com.example.marketplace_backend.common.*;
import com.example.marketplace_backend.message.PrivateMessageService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api")
public class TradeController {
    private final TradeService service;
    public TradeController(TradeService service){this.service=service;}
    public record Apply(@Size(max=500) String buyerNote){}
    public record Reason(@NotBlank @Size(max=255) String reason){}
    @PostMapping("/products/{id}/trades") @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<TradeService.View> apply(@PathVariable @Positive Long id,@Valid @RequestBody Apply input){return ApiResponse.ok(service.apply(id,input.buyerNote()));}
    @GetMapping("/users/me/purchases")
    public ApiResponse<PageResponse<TradeService.View>> purchases(@RequestParam(required=false) Trade.Status status,
            @RequestParam(required=false) @Positive Long productId,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){return ApiResponse.ok(service.list(false,status,productId,page,size));}
    @GetMapping("/users/me/sales")
    public ApiResponse<PageResponse<TradeService.View>> sales(@RequestParam(required=false) Trade.Status status,
            @RequestParam(required=false) @Positive Long productId,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){return ApiResponse.ok(service.list(true,status,productId,page,size));}
    @GetMapping("/trades/{id}") public ApiResponse<TradeService.Detail> detail(@PathVariable @Positive Long id){return ApiResponse.ok(service.detail(id));}
    @PostMapping("/trades/{id}/accept") public ApiResponse<TradeService.View> accept(@PathVariable @Positive Long id){return ApiResponse.ok(service.accept(id));}
    @PostMapping("/trades/{id}/reject") public ApiResponse<TradeService.View> reject(@PathVariable @Positive Long id,@Valid @RequestBody Reason input){return ApiResponse.ok(service.reject(id,input.reason()));}
    @PostMapping("/trades/{id}/cancel") public ApiResponse<TradeService.View> cancel(@PathVariable @Positive Long id,@Valid @RequestBody Reason input){return ApiResponse.ok(service.cancel(id,input.reason()));}
    @PostMapping("/trades/{id}/complete") public ApiResponse<TradeService.View> complete(@PathVariable @Positive Long id){return ApiResponse.ok(service.complete(id));}
    @PostMapping("/trades/{id}/conversation") public ApiResponse<PrivateMessageService.ConversationView> conversation(@PathVariable @Positive Long id){return ApiResponse.ok(service.conversation(id));}
}
