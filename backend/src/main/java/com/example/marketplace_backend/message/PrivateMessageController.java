package com.example.marketplace_backend.message;

import com.example.marketplace_backend.common.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/private-messages")
public class PrivateMessageController {
    private final PrivateMessageService service;
    public PrivateMessageController(PrivateMessageService service) { this.service = service; }

    public record Open(@NotNull @Positive Long productId) {}
    public record Send(@NotBlank @Size(max = 2000) String content,
                       @NotBlank @Pattern(regexp = "[A-Za-z0-9-]{16,64}") String clientId) {}
    public record Read(@NotNull @Positive Long throughId) {}
    public record Unread(long count) {}

    @GetMapping("/unread-count") public ApiResponse<Unread> unread() {
        return ApiResponse.ok(new Unread(service.unreadCount()));
    }
    @PostMapping("/conversations") public ApiResponse<PrivateMessageService.ConversationView> open(@Valid @RequestBody Open input) {
        return ApiResponse.ok(service.openForProduct(input.productId()));
    }
    @GetMapping("/conversations") public ApiResponse<PageResponse<PrivateMessageService.ConversationView>> list(
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(service.inbox(page, size));
    }
    @GetMapping("/conversations/{id}") public ApiResponse<PrivateMessageService.ConversationView> detail(@PathVariable Long id) {
        return ApiResponse.ok(service.detail(id));
    }
    @GetMapping("/conversations/{id}/messages") public ApiResponse<PrivateMessageService.MessageWindow> messages(
            @PathVariable Long id, @RequestParam(required = false) Long beforeId, @RequestParam(required = false) Long afterId) {
        return ApiResponse.ok(service.history(id, beforeId, afterId));
    }
    @PostMapping("/conversations/{id}/messages") public ApiResponse<PrivateMessageService.MessageView> send(
            @PathVariable Long id, @Valid @RequestBody Send input) {
        return ApiResponse.ok(service.send(id, input.content(), input.clientId()));
    }
    @PostMapping("/conversations/{id}/read") public ApiResponse<PrivateMessageService.ConversationView> read(
            @PathVariable Long id, @Valid @RequestBody Read input) {
        return ApiResponse.ok(service.markRead(id, input.throughId()));
    }
}
