package com.example.marketplace_backend.category;

import java.util.*;
import com.example.marketplace_backend.admin.AdminLogService;
import com.example.marketplace_backend.common.BusinessException;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryService {
    private final CategoryRepository categories;
    private final AdminLogService logs;

    public CategoryService(CategoryRepository categories, AdminLogService logs) {
        this.categories = categories;
        this.logs = logs;
    }

    public record Input(@NotBlank @Size(max = 40) String name, @NotNull Boolean enabled,
                        @NotNull @Min(0) @Max(9999) Integer sortOrder, @NotBlank @Size(max = 255) String reason) {}

    public record View(Long id, String name, boolean enabled, int sortOrder) {
        static View from(Category c) { return new View(c.id, c.name, c.enabled, c.sortOrder); }
    }

    @Transactional(readOnly = true)
    public List<View> list(boolean all) {
        List<Category> rows = all
                ? categories.findAllByOrderBySortOrderAscIdAsc()
                : categories.findByEnabledTrueOrderBySortOrderAscIdAsc();
        return rows.stream().map(View::from).toList();
    }

    @Transactional
    public View save(Long id, Input input) {
        String name = input.name().strip();
        if (name.isEmpty()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "分类名称不能为空");
        }
        Category c = id == null
                ? new Category(name, input.sortOrder())
                : categories.lock(id).orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "分类不存在"));
        if (categories.existsByNameIgnoreCaseAndIdNot(name, id == null ? -1L : id)) {
            throw new BusinessException(HttpStatus.CONFLICT, "分类名称已存在");
        }
        c.name = name;
        c.enabled = input.enabled();
        c.sortOrder = input.sortOrder();
        categories.saveAndFlush(c);
        logs.record(id == null ? "CREATE_CATEGORY" : "UPDATE_CATEGORY", "CATEGORY", c.id, input.reason());
        return View.from(c);
    }
}
