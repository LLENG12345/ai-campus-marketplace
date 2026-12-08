-- 第五轮：商品举报表（MySQL 8，迁移 010）
-- 举报引用商品/用户仅用逻辑 ID，不建外键：商品软删除后仍要保留举报与处理历史。
CREATE TABLE IF NOT EXISTS reports (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    product_id   BIGINT       NOT NULL,
    reporter_id  BIGINT       NOT NULL,
    reason       VARCHAR(500) NOT NULL COMMENT '举报理由',
    status       VARCHAR(24)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / RESOLVED_BLOCKED / DISMISSED',
    handled_by   BIGINT       NULL     COMMENT '处理管理员 ID',
    admin_note   VARCHAR(255) NULL     COMMENT '处理说明',
    handled_at   DATETIME(6)  NULL,
    created_at   DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_reports_status_id (status, id),
    KEY idx_reports_product_id (product_id, id),
    KEY idx_reports_reporter_id (reporter_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '商品举报';
