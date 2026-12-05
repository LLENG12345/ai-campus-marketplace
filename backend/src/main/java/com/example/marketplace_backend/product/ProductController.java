package com.example.marketplace_backend.product;
import com.example.marketplace_backend.common.*;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api")
public class ProductController {
    private final ProductService service;
    public ProductController(ProductService service){this.service=service;}
    @GetMapping("/products") public ApiResponse<PageResponse<ProductService.View>> list(
            @RequestParam(required=false) String keyword, @RequestParam(required=false) Long categoryId,
            @RequestParam(required=false) java.math.BigDecimal minPrice, @RequestParam(required=false) java.math.BigDecimal maxPrice,
            @RequestParam(required=false) Product.Condition condition,
            @RequestParam(defaultValue="LATEST") ProductSearch.Order sort,
            @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size) {
        return ApiResponse.ok(service.search(new ProductSearch(keyword,categoryId,minPrice,maxPrice,condition,sort),page,size));
    }
    @GetMapping("/products/{id:[0-9]+}") public ApiResponse<ProductService.View> detail(@PathVariable Long id){return ApiResponse.ok(service.detail(id));}
    @GetMapping("/users/me/products") public ApiResponse<PageResponse<ProductService.View>> mine(@RequestParam(required=false) Product.Status status,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){return ApiResponse.ok(service.list(null,status,page,size,"mine"));}
    @PostMapping("/products") public ApiResponse<ProductService.View> create(@Valid @RequestBody ProductService.Input input){return ApiResponse.ok(service.create(input));}
    @PutMapping("/products/{id}") public ApiResponse<ProductService.View> edit(@PathVariable Long id,@Valid @RequestBody ProductService.Input input){return ApiResponse.ok(service.edit(id,input));}
    @PostMapping("/products/{id}/publish") public ApiResponse<ProductService.View> publish(@PathVariable Long id){return ApiResponse.ok(service.action(id,"publish"));}
    @PostMapping("/products/{id}/off-shelf") public ApiResponse<ProductService.View> off(@PathVariable Long id){return ApiResponse.ok(service.action(id,"off-shelf"));}
    @DeleteMapping("/products/{id}") public ApiResponse<Void> delete(@PathVariable Long id){service.action(id,"delete");return ApiResponse.ok(null);}
    @GetMapping("/admin/products") public ApiResponse<PageResponse<ProductService.View>> adminList(@RequestParam(required=false) Long categoryId,@RequestParam(required=false) Product.Status status,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){return ApiResponse.ok(service.list(categoryId,status,page,size,"admin"));}
    @PostMapping("/admin/products/{id}/block") public ApiResponse<ProductService.View> block(@PathVariable Long id,@Valid @RequestBody ProductService.Reason reason){return ApiResponse.ok(service.block(id,reason.reason()));}
}
