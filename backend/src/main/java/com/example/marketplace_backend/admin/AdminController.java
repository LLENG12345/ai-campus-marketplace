package com.example.marketplace_backend.admin;

import com.example.marketplace_backend.common.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    private final AdminUserService users;
    private final AdminLogService logs;

    public AdminController(AdminUserService users, AdminLogService logs) {
        this.users = users;
        this.logs = logs;
    }

    @GetMapping("/users")
    public ApiResponse<PageResponse<AdminUserService.AdminUserView>> users(
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(users.list(keyword, page, size));
    }

    public record Status(@NotNull Boolean enabled, @NotBlank @Size(max = 255) String reason) {}

    @PatchMapping("/users/{id}/status")
    public ApiResponse<Void> status(@PathVariable @Positive Long id, @Valid @RequestBody Status request) {
        users.changeStatus(id, request.enabled(), request.reason());
        return ApiResponse.ok(null);
    }

    @GetMapping("/operation-logs")
    public ApiResponse<PageResponse<AdminOperationLog>> logs(
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(logs.list(page, size));
    }
}
