package com.example.marketplace_backend.ai.admin;

import com.example.marketplace_backend.ai.AiCallLogService;
import com.example.marketplace_backend.ai.dto.AiDtos;
import com.example.marketplace_backend.common.ApiResponse;
import com.example.marketplace_backend.common.PageResponse;
import org.springframework.web.bind.annotation.*;

/** 管理端 AI 审计与风险复核查询，仅 ADMIN 可见（由 SecurityConfig 统一约束）。 */
@RestController
@RequestMapping("/api/admin/ai")
public class AdminAiController {
    private final AiCallLogService callLogs;
    private final AdminAiRiskService risks;

    public AdminAiController(AiCallLogService callLogs, AdminAiRiskService risks) {
        this.callLogs = callLogs;
        this.risks = risks;
    }

    @GetMapping("/logs")
    public ApiResponse<PageResponse<AiDtos.LogView>> logs(@RequestParam(required = false) String type,
                                                          @RequestParam(required = false) String status,
                                                          @RequestParam(defaultValue = "1") int page,
                                                          @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(callLogs.list(type, status, page, size));
    }

    @GetMapping("/risks")
    public ApiResponse<PageResponse<AiDtos.RiskView>> risks(@RequestParam(required = false) String level,
                                                            @RequestParam(required = false) Boolean stale,
                                                            @RequestParam(defaultValue = "1") int page,
                                                            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(risks.risks(level, stale, page, size));
    }
}
