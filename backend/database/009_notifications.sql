-- 第五轮：站内通知表（MySQL 8，迁移 009）
-- 通知是追加型事件，引用 userId/交易/商品仅用逻辑 ID，不建外键：
-- 商品为软删除、通知要保留历史，外键会阻碍归档与历史保留（同 008 的审计日志策略）。
CREATE TABLE IF NOT EXISTS notifications (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    user_id     BIGINT       NOT NULL COMMENT '接收者',
    type        VARCHAR(24)  NOT NULL COMMENT 'TRADE_APPLIED / TRADE_ACCEPTED / TRADE_REJECTED / TRADE_CANCELLED / TRADE_COMPLETED / SYSTEM',
    title       VARCHAR(120) NOT NULL,
    content     VARCHAR(500) NOT NULL,
    ref_type    VARCHAR(20)  NULL     COMMENT '跳转类型：TRADE / PRODUCT / REPORT',
    ref_id      BIGINT       NULL     COMMENT '跳转目标 ID',
    read_at     DATETIME(6)  NULL     COMMENT '已读时间，NULL 表示未读',
    created_at  DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    KEY idx_notifications_user_read (user_id, read_at, id),
    KEY idx_notifications_user_id (user_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '站内通知';
