package com.example.marketplace_backend.ai;

import java.time.Instant;
import jakarta.persistence.*;

@Entity
@Table(name = "ai_call_logs")
public class AiCallLog {
    public enum Status { SUCCESS, FAILED, INVALID }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "call_type", nullable = false, length = 20)
    public String callType;

    @Column(name = "user_id", nullable = false)
    public Long userId;

    @Column(name = "product_id")
    public Long productId;

    @Column(name = "model", nullable = false, length = 80)
    public String model;

    @Column(name = "status", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    public Status status;

    @Column(name = "error_code", length = 40)
    public String errorCode;

    @Column(name = "risk_level", length = 10)
    public String riskLevel;

    @Column(name = "content_hash", length = 64)
    public String contentHash;

    @Column(name = "latency_ms", nullable = false)
    public int latencyMs;

    /** 结构化结果（已脱敏，绝不含原始 Prompt、密钥或完整用户描述）。 */
    @Column(name = "result_json", columnDefinition = "TEXT")
    public String resultJson;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    protected AiCallLog() {}

    public AiCallLog(String callType, Long userId, Long productId, String model, Status status,
                     String errorCode, String riskLevel, String contentHash,
                     int latencyMs, String resultJson) {
        this.callType = callType;
        this.userId = userId;
        this.productId = productId;
        this.model = model;
        this.status = status;
        this.errorCode = errorCode;
        this.riskLevel = riskLevel;
        this.contentHash = contentHash;
        this.latencyMs = latencyMs;
        this.resultJson = resultJson;
        this.createdAt = Instant.now();
    }
}
