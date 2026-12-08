package com.example.marketplace_backend.ai.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import com.example.marketplace_backend.product.Product;
import jakarta.validation.constraints.*;

/** AI 接口的请求与响应契约。字段名与《第四轮AI方案》第 4 节保持一致。 */
public final class AiDtos {
    private AiDtos() {}

    public record ClassifyInput(
            @NotBlank @Size(max = 100) String title,
            @NotBlank @Size(max = 5000) String description) {}

    public enum Mode { GENERATE, POLISH }

    public record DescribeInput(
            @NotNull Mode mode,
            @NotBlank @Size(max = 100) String title,
            @NotNull Product.Condition condition,
            @NotNull @DecimalMin("0.00") @DecimalMax("99999999.99") BigDecimal price,
            @DecimalMin("0.00") @DecimalMax("99999999.99") BigDecimal originalPrice,
            @Size(max = 100) String location,
            @Size(max = 5000) String description,
            Boolean refresh) {}

    public record RiskInput(
            @NotBlank @Size(max = 100) String title,
            @NotBlank @Size(max = 5000) String description,
            @Positive Long productId) {}

    public record Alternative(Long categoryId, String categoryName, String reason) {}

    public record ClassifyResult(Long categoryId, String categoryName, String reason,
                                 List<Alternative> alternatives, String contentHash, Long callId) {}

    public record DescribeResult(String description, String notes, Long callId) {}

    public record RiskResult(String level, List<String> reasons, List<String> suggestions,
                             String contentHash, Instant checkedAt, Long callId) {}

    public record Status(boolean enabled, String provider, String model) {}

    public record LogView(Long id, String callType, Long userId, Long productId, String model,
                          String status, String errorCode, String riskLevel, String contentHash,
                          int latencyMs, String resultJson, Instant createdAt) {}

    public record RiskView(Long callId, Long productId, String productTitle, String level,
                           List<String> reasons, List<String> suggestions, String contentHash,
                           boolean stale, Instant checkedAt) {}
}
