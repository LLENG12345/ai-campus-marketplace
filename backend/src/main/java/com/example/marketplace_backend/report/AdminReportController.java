package com.example.marketplace_backend.report;

import com.example.marketplace_backend.common.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/reports")
public class AdminReportController {
    private final ReportService service;
    public AdminReportController(ReportService service) { this.service = service; }

    public record Decision(@NotBlank String decision, @NotBlank @Size(max = 255) String note) {}

    @GetMapping
    public ApiResponse<PageResponse<ReportService.View>> list(
            @RequestParam(required = false) Report.Status status,
            @RequestParam(required = false) Long productId,
            @RequestParam(required = false) Long reporterId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(service.adminList(status, productId, reporterId, page, size));
    }

    @PostMapping("/{id}/handle")
    public ApiResponse<ReportService.View> handle(@PathVariable @Positive Long id,
                                                  @Valid @RequestBody Decision input) {
        return ApiResponse.ok(service.handle(id, input.decision(), input.note()));
    }
}
