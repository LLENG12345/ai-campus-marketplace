package com.example.marketplace_backend.report;

import com.example.marketplace_backend.common.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class ReportController {
    private final ReportService service;
    public ReportController(ReportService service) { this.service = service; }

    public record Reason(@NotBlank @Size(max = 500) String reason) {}

    @PostMapping("/products/{id}/reports")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ReportService.View> create(@PathVariable @Positive Long id, @Valid @RequestBody Reason input) {
        return ApiResponse.ok(service.create(id, input.reason()));
    }
}
