package com.example.marketplace_backend.ai;

import java.time.Instant;
import java.util.*;
import com.example.marketplace_backend.ai.dto.AiDtos;
import com.example.marketplace_backend.common.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * AI 调用审计。写入使用 REQUIRES_NEW：无论业务请求最终成功与否，
 * 一次 AI 尝试都要留下可追溯的记录；日志失败只告警，不改变业务结果。
 */
@Service
public class AiCallLogService {
    private static final Logger log = LoggerFactory.getLogger(AiCallLogService.class);
    static final long REUSE_WINDOW_SECONDS = 30;

    private final AiCallLogRepository logs;

    public AiCallLogService(AiCallLogRepository logs) {
        this.logs = logs;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Long record(String callType, Long userId, Long productId, String model, AiCallLog.Status status,
                       String errorCode, String riskLevel, String contentHash, int latencyMs, String resultJson) {
        AiCallLog entry = new AiCallLog(callType, userId, productId, safeModel(model), status, errorCode,
                riskLevel, contentHash, Math.max(0, latencyMs), resultJson);
        logs.saveAndFlush(entry);
        return entry.id;
    }

    /** 写日志失败时返回 null，绝不让审计故障影响用户拿到的 AI 结果。 */
    public Long recordQuietly(String callType, Long userId, Long productId, String model, AiCallLog.Status status,
                              String errorCode, String riskLevel, String contentHash, int latencyMs, String resultJson) {
        try {
            return record(callType, userId, productId, model, status, errorCode, riskLevel, contentHash,
                    latencyMs, resultJson);
        } catch (RuntimeException ex) {
            log.warn("Failed to persist AI call log: type={} status={}", callType, status, ex);
            return null;
        }
    }

    @Transactional(readOnly = true)
    public Optional<AiCallLog> recentSuccess(String callType, Long userId, String contentHash) {
        Instant after = Instant.now().minusSeconds(REUSE_WINDOW_SECONDS);
        return logs.findTop1ByCallTypeAndUserIdAndContentHashAndStatusAndCreatedAtAfterOrderByIdDesc(
                callType, userId, contentHash, AiCallLog.Status.SUCCESS, after);
    }

    /**
     * 风险预检的商品维度缓存命中。
     *
     * <p>风险结论必须能追溯到具体商品：手工预检（productId 为空）或另一件商品的记录
     * 不能直接当作当前商品的检测凭证，否则管理端复核列表会漏掉商品或归错商品。</p>
     */
    @Transactional(readOnly = true)
    public Optional<AiCallLog> recentRiskSuccess(Long userId, String contentHash, Long productId) {
        Instant after = Instant.now().minusSeconds(REUSE_WINDOW_SECONDS);
        return productId == null
                ? logs.findTop1ByCallTypeAndUserIdAndContentHashAndProductIdIsNullAndStatusAndCreatedAtAfterOrderByIdDesc(
                        "RISK_CHECK", userId, contentHash, AiCallLog.Status.SUCCESS, after)
                : logs.findTop1ByCallTypeAndUserIdAndContentHashAndProductIdAndStatusAndCreatedAtAfterOrderByIdDesc(
                        "RISK_CHECK", userId, contentHash, productId, AiCallLog.Status.SUCCESS, after);
    }

    @Transactional(readOnly = true)
    public PageResponse<AiDtos.LogView> list(String callType, String status, int page, int size) {
        PageRequest request = PageResponse.request(page, size);
        Specification<AiCallLog> spec = (root, query, cb) -> cb.conjunction();
        if (callType != null && !callType.isBlank()) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("callType"), callType.strip()));
        }
        if (status != null && !status.isBlank()) {
            AiCallLog.Status parsed;
            try {
                parsed = AiCallLog.Status.valueOf(status.strip().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw new BusinessException(org.springframework.http.HttpStatus.BAD_REQUEST, "未知的调用状态: " + status);
            }
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), parsed));
        }
        Page<AiCallLog> result = logs.findAll(spec, request);
        return new PageResponse<>(result.getContent().stream().map(AiCallLogService::view).toList(),
                result.getTotalElements(), result.getNumber() + 1, result.getSize());
    }

    @Transactional(readOnly = true)
    public List<AiCallLog> highRiskLogs(String level, int limit) {
        Specification<AiCallLog> spec = (root, query, cb) -> cb.and(
                cb.equal(root.get("callType"), "RISK_CHECK"),
                cb.equal(root.get("riskLevel"), level),
                cb.isNotNull(root.get("productId")));
        return logs.findAll(spec, PageRequest.of(0, Math.min(limit, 1000),
                Sort.by(Sort.Direction.DESC, "id"))).getContent();
    }

    static AiDtos.LogView view(AiCallLog entry) {
        String result = entry.resultJson;
        if (result != null && result.length() > 2000) result = result.substring(0, 2000) + "...";
        return new AiDtos.LogView(entry.id, entry.callType, entry.userId, entry.productId, entry.model,
                entry.status.name(), entry.errorCode, entry.riskLevel, entry.contentHash,
                entry.latencyMs, result, entry.createdAt);
    }

    private static String safeModel(String model) {
        String value = model == null ? "" : model.strip();
        return value.isEmpty() ? "unknown" : (value.length() > 80 ? value.substring(0, 80) : value);
    }
}
