package com.example.marketplace_backend.category;
import java.util.List;
import com.example.marketplace_backend.common.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api")
public class CategoryController {
    private final CategoryService service;
    public CategoryController(CategoryService service){this.service=service;}
    @GetMapping("/categories") public ApiResponse<List<CategoryService.View>> list(){return ApiResponse.ok(service.list(false));}
    @GetMapping("/admin/categories") public ApiResponse<List<CategoryService.View>> all(){return ApiResponse.ok(service.list(true));}
    @PostMapping("/admin/categories") public ApiResponse<CategoryService.View> create(@Valid @RequestBody CategoryService.Input input){return ApiResponse.ok(service.save(null,input));}
    @PutMapping("/admin/categories/{id}") public ApiResponse<CategoryService.View> update(@PathVariable Long id,@Valid @RequestBody CategoryService.Input input){return ApiResponse.ok(service.save(id,input));}
}
