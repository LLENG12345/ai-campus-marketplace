-- 第四轮：AI 调用审计表（MySQL 8，迁移 008）
-- 只记录调用元数据与结构化结果，绝不保存密钥、原始 Prompt 或完整商品描述。
CREATE TABLE IF NOT EXISTS ai_call_logs (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    call_type     VARCHAR(20)  NOT NULL COMMENT 'CLASSIFY / DESCRIBE / RISK_CHECK',
    user_id       BIGINT       NOT NULL,
    product_id    BIGINT       NULL,
    model         VARCHAR(80)  NOT NULL,
    status        VARCHAR(20)  NOT NULL COMMENT 'SUCCESS / FAILED / INVALID',
    error_code    VARCHAR(40)  NULL,
    risk_level    VARCHAR(10)  NULL COMMENT '仅 RISK_CHECK 成功时有值：LOW / MEDIUM / HIGH',
    content_hash  CHAR(64)     NOT NULL COMMENT '标题+描述规范化后的 SHA-256',
    latency_ms    INT          NOT NULL DEFAULT 0,
    result_json   TEXT         NULL,
    created_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_ai_logs_user_time (user_id, created_at),
    KEY idx_ai_logs_type_time (call_type, created_at),
    KEY idx_ai_logs_risk (call_type, risk_level, content_hash)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI 调用审计日志';
