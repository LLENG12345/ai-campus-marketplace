package com.example.marketplace_backend.common;

import org.springframework.http.HttpStatus;

public class BusinessException extends RuntimeException {
    private final HttpStatus status;
    private final Integer retryAfterSeconds;

    public BusinessException(HttpStatus status, String message) {
        this(status, message, null);
    }

    public BusinessException(HttpStatus status, String message, Integer retryAfterSeconds) {
        super(message);
        this.status = status;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public HttpStatus getStatus() {
        return status;
    }

    /** 仅在 429 等需要提示客户端重试间隔的场景使用，其余为 null。 */
    public Integer getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
