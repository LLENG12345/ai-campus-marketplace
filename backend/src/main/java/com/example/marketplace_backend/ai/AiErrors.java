package com.example.marketplace_backend.ai;

import com.example.marketplace_backend.ai.client.LlmException;
import com.example.marketplace_backend.common.BusinessException;
import org.springframework.http.HttpStatus;

/** 上游错误到业务错误码/HTTP 状态的唯一映射点（ADR-006）。 */
public final class AiErrors {
    public static final String DISABLED = "AI_DISABLED";
    public static final String TIMEOUT = "AI_TIMEOUT";
    public static final String RATE_LIMITED = "AI_RATE_LIMITED";
    public static final String CONFIG_INVALID = "AI_CONFIG_INVALID";
    public static final String UNAVAILABLE = "AI_UNAVAILABLE";
    public static final String BAD_RESPONSE = "AI_BAD_RESPONSE";

    private AiErrors() {}

    public static BusinessException disabled() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI 功能未启用或未配置密钥，请联系管理员");
    }

    public static String code(LlmException.Kind kind) {
        return switch (kind) {
            case TIMEOUT -> TIMEOUT;
            case RATE_LIMITED -> RATE_LIMITED;
            case CONFIG_INVALID -> CONFIG_INVALID;
            case UNAVAILABLE -> UNAVAILABLE;
            case BAD_RESPONSE -> BAD_RESPONSE;
        };
    }

    public static BusinessException toBusiness(LlmException ex) {
        return switch (ex.getKind()) {
            case TIMEOUT -> new BusinessException(HttpStatus.GATEWAY_TIMEOUT, "AI 服务响应超时，请稍后重试");
            case RATE_LIMITED -> new BusinessException(HttpStatus.TOO_MANY_REQUESTS,
                    "AI 服务繁忙，请稍后再试", ex.getRetryAfterSeconds());
            case CONFIG_INVALID -> new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI 服务配置无效，请联系管理员");
            case UNAVAILABLE -> new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI 服务暂时不可用，请稍后重试");
            case BAD_RESPONSE -> new BusinessException(HttpStatus.BAD_GATEWAY, "AI 返回内容无法解析，请重试");
        };
    }
}
