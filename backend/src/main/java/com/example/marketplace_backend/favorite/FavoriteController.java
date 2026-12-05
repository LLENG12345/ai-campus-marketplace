package com.example.marketplace_backend.favorite;

import com.example.marketplace_backend.common.*;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api")
public class FavoriteController {
    private final FavoriteService service;
    public FavoriteController(FavoriteService service){this.service=service;}
    @GetMapping("/products/{id}/favorite") public ApiResponse<FavoriteService.State> state(@PathVariable @Positive Long id){return ApiResponse.ok(service.state(id));}
    @PutMapping("/products/{id}/favorite") public ApiResponse<FavoriteService.State> add(@PathVariable @Positive Long id){return ApiResponse.ok(service.add(id));}
    @DeleteMapping("/products/{id}/favorite") public ApiResponse<FavoriteService.State> remove(@PathVariable @Positive Long id){return ApiResponse.ok(service.remove(id));}
    @GetMapping("/users/me/favorites") public ApiResponse<PageResponse<FavoriteService.Entry>> mine(
            @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){return ApiResponse.ok(service.mine(page,size));}
}
