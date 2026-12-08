package com.example.marketplace_backend.ai;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface AiCallLogRepository extends JpaRepository<AiCallLog, Long>, JpaSpecificationExecutor<AiCallLog> {
    /** 30 秒复用窗口内最近一次成功调用。 */
    Optional<AiCallLog> findTop1ByCallTypeAndUserIdAndContentHashAndStatusAndCreatedAtAfterOrderByIdDesc(
            String callType, Long userId, String contentHash, AiCallLog.Status status, java.time.Instant after);

    boolean existsByCallTypeAndUserIdAndCreatedAtAfter(String callType, Long userId, java.time.Instant after);

    /** 举报处置时关联查看某商品最近一次 HIGH 风险预检。 */
    Optional<AiCallLog> findTop1ByProductIdAndCallTypeAndRiskLevelOrderByIdDesc(Long productId, String callType, String riskLevel);
}
