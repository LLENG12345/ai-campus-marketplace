package com.example.marketplace_backend.notification;

import com.example.marketplace_backend.common.*;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {
    private final NotificationService service;
    public NotificationController(NotificationService service) { this.service = service; }

    @GetMapping
    public ApiResponse<PageResponse<NotificationService.View>> mine(
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(service.mine(page, size));
    }

    @GetMapping("/unread-count")
    public ApiResponse<NotificationService.Unread> unread() {
        return ApiResponse.ok(service.unread());
    }

    @PutMapping("/{id}/read")
    public ApiResponse<NotificationService.View> markRead(@PathVariable @Positive Long id) {
        return ApiResponse.ok(service.markRead(id));
    }

    @PutMapping("/read-all")
    public ApiResponse<NotificationService.Unread> markAllRead() {
        return ApiResponse.ok(service.markAllRead());
    }
}
