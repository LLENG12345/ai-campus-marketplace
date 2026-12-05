package com.example.marketplace_backend.ai.client;

/**
 * 上游调用失败的统一异常。AiService 负责把它映射为 HTTP 状态码与稳定的 error_code，
 * 客户端不得把供应商原始错误细节直接暴露给前端。
 */
public class LlmException extends RuntimeException {
    public enum Kind {
        /** 连接或读取超时。 */
        TIMEOUT,
        /** 上游限流，可能带 Retry-After。 */
        RATE_LIMITED,
        /** 密钥/权限配置无效（401、403）。 */
        CONFIG_INVALID,
        /** 上游不可用（5xx、402 余额不足、网络错误）。 */
        UNAVAILABLE,
        /** 上游返回 200 但内容不是可解析的 JSON。 */
        BAD_RESPONSE
    }

    private final Kind kind;
    private final Integer retryAfterSeconds;

    public LlmException(Kind kind, String message) {
        this(kind, message, null, null);
    }

    public LlmException(Kind kind, String message, Throwable cause) {
        this(kind, message, null, cause);
    }

    public LlmException(Kind kind, String message, Integer retryAfterSeconds, Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public Kind getKind() { return kind; }

    public Integer getRetryAfterSeconds() { return retryAfterSeconds; }

    public static LlmException timeout(Throwable cause) {
        return new LlmException(Kind.TIMEOUT, "调用 AI 服务超时", cause);
    }

    public static LlmException unavailable(String message, Throwable cause) {
        return new LlmException(Kind.UNAVAILABLE, message, cause);
    }

    public static LlmException badResponse(String message) {
        return new LlmException(Kind.BAD_RESPONSE, message, null, null);
    }
}
