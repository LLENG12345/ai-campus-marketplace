package com.example.marketplace_backend.ai;

import com.example.marketplace_backend.ai.dto.AiDtos;
import com.example.marketplace_backend.common.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/ai")
public class AiController {
    private final AiService service;

    public AiController(AiService service) {
        this.service = service;
    }

    @GetMapping("/status")
    public ApiResponse<AiDtos.Status> status() {
        return ApiResponse.ok(service.status());
    }

    @PostMapping("/classify")
    public ApiResponse<AiDtos.ClassifyResult> classify(@Valid @RequestBody AiDtos.ClassifyInput input) {
        return ApiResponse.ok(service.classify(input));
    }

    @PostMapping("/describe")
    public ApiResponse<AiDtos.DescribeResult> describe(@Valid @RequestBody AiDtos.DescribeInput input) {
        return ApiResponse.ok(service.describe(input));
    }

    @PostMapping("/risk-check")
    public ApiResponse<AiDtos.RiskResult> riskCheck(@Valid @RequestBody AiDtos.RiskInput input) {
        return ApiResponse.ok(service.riskCheck(input));
    }
}
