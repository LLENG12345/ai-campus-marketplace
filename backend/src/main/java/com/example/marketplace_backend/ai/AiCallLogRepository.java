package com.example.marketplace_backend.ai;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface AiCallLogRepository extends JpaRepository<AiCallLog, Long>, JpaSpecificationExecutor<AiCallLog> {
    /** 30 秒复用窗口内最近一次成功调用。 */
    Optional<AiCallLog> findTop1ByCallTypeAndUserIdAndContentHashAndStatusAndCreatedAtAfterOrderByIdDesc(
            String callType, Long userId, String contentHash, AiCallLog.Status status, java.time.Instant after);

    /** 30 秒复用窗口内同一商品最近一次成功调用（商品维度命中，可直接返回）。 */
    Optional<AiCallLog> findTop1ByCallTypeAndUserIdAndContentHashAndProductIdAndStatusAndCreatedAtAfterOrderByIdDesc(
            String callType, Long userId, String contentHash, Long productId, AiCallLog.Status status,
            java.time.Instant after);

    /** 30 秒复用窗口内“未关联商品”的最近一次成功调用（手工预检）。 */
    Optional<AiCallLog> findTop1ByCallTypeAndUserIdAndContentHashAndProductIdIsNullAndStatusAndCreatedAtAfterOrderByIdDesc(
            String callType, Long userId, String contentHash, AiCallLog.Status status, java.time.Instant after);

    boolean existsByCallTypeAndUserIdAndCreatedAtAfter(String callType, Long userId, java.time.Instant after);

    /** 举报处置时关联查看某商品最近一次 HIGH 风险预检。 */
    Optional<AiCallLog> findTop1ByProductIdAndCallTypeAndRiskLevelOrderByIdDesc(Long productId, String callType, String riskLevel);
}
