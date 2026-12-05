-- Apply after 001 -> 002 -> 003 to the explicitly selected database. No existing data is changed.
CREATE TABLE IF NOT EXISTS favorites (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    CONSTRAINT uk_favorites_user_product UNIQUE (user_id, product_id),
    CONSTRAINT fk_favorites_user FOREIGN KEY (user_id) REFERENCES users(id),
    CONSTRAINT fk_favorites_product FOREIGN KEY (product_id) REFERENCES products(id),
    INDEX idx_favorites_mine (user_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- MySQL 8.4 EXPLAIN ANALYZE on 50k products/100 sellers showed ordered LIMIT scans
-- with these indexes, replacing scans + filesort. See docs/第三轮搜索与收藏.md.
-- No title/description B-tree: a contains search cannot use its leftmost prefix.
SET @latest_sql = IF((SELECT COUNT(*) FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='products' AND INDEX_NAME='idx_products_latest')=0,
 'CREATE INDEX idx_products_latest ON products(status,deleted,created_at,id)', 'SELECT 1');
PREPARE latest_stmt FROM @latest_sql;
EXECUTE latest_stmt;
DEALLOCATE PREPARE latest_stmt;
SET @price_sql = IF((SELECT COUNT(*) FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='products' AND INDEX_NAME='idx_products_price')=0,
 'CREATE INDEX idx_products_price ON products(status,deleted,price,id)', 'SELECT 1');
PREPARE price_stmt FROM @price_sql;
EXECUTE price_stmt;
DEALLOCATE PREPARE price_stmt;
