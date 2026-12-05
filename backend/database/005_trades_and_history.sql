-- Apply after 001 -> 002 -> 003 -> 004, to the explicitly selected project database.
-- Additive only. No seed accounts, no updates/deletes of historical products, favorites or messages.
CREATE TABLE IF NOT EXISTS trades (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 product_id BIGINT NOT NULL,
 buyer_id BIGINT NOT NULL,
 seller_id BIGINT NOT NULL,
 product_title VARCHAR(100) NOT NULL,
 agreed_price DECIMAL(10,2) NOT NULL,
 category_name VARCHAR(40) NOT NULL,
 item_condition VARCHAR(24) NOT NULL,
 location VARCHAR(100) NOT NULL,
 product_version BIGINT NOT NULL,
 buyer_note VARCHAR(500) NOT NULL DEFAULT '',
 status VARCHAR(24) NOT NULL,
 reason_code VARCHAR(40) NOT NULL,
 reason VARCHAR(255) NOT NULL,
 created_at TIMESTAMP(6) NOT NULL,
 updated_at TIMESTAMP(6) NOT NULL,
 accepted_at TIMESTAMP(6) NULL,
 completed_at TIMESTAMP(6) NULL,
 ended_at TIMESTAMP(6) NULL,
 active_buyer_id BIGINT GENERATED ALWAYS AS (CASE WHEN status IN ('PENDING','ACCEPTED') THEN buyer_id ELSE NULL END),
 accepted_product_id BIGINT GENERATED ALWAYS AS (CASE WHEN status='ACCEPTED' THEN product_id ELSE NULL END),
 CONSTRAINT fk_trade_product FOREIGN KEY(product_id) REFERENCES products(id),
 CONSTRAINT fk_trade_buyer FOREIGN KEY(buyer_id) REFERENCES users(id),
 CONSTRAINT fk_trade_seller FOREIGN KEY(seller_id) REFERENCES users(id),
 CONSTRAINT uk_trade_active_buyer UNIQUE(product_id,active_buyer_id),
 CONSTRAINT uk_trade_accepted_product UNIQUE(accepted_product_id),
 CONSTRAINT uk_trade_product_identity UNIQUE(product_id,id),
 CONSTRAINT ck_trade_parties CHECK(buyer_id<>seller_id),
 CONSTRAINT ck_trade_price CHECK(agreed_price>=0),
 CONSTRAINT ck_trade_status CHECK(status IN ('PENDING','ACCEPTED','REJECTED','CANCELLED','COMPLETED')),
 CONSTRAINT ck_trade_condition CHECK(item_condition IN ('NEW','LIKE_NEW','GOOD','USED')),
 CONSTRAINT ck_trade_reason CHECK(CHAR_LENGTH(TRIM(reason))>0 AND reason_code IN
  ('APPLIED','ACCEPTED_BY_SELLER','REJECTED_BY_SELLER','CANCELLED_BY_BUYER','CANCELLED_BY_SELLER',
   'OTHER_APPLICATION_ACCEPTED','COMPLETED_BY_BUYER','PRODUCT_BLOCKED')),
 CONSTRAINT ck_trade_times CHECK(
  (status='PENDING' AND accepted_at IS NULL AND completed_at IS NULL AND ended_at IS NULL) OR
  (status='ACCEPTED' AND accepted_at IS NOT NULL AND completed_at IS NULL AND ended_at IS NULL) OR
  (status='REJECTED' AND accepted_at IS NULL AND completed_at IS NULL AND ended_at IS NOT NULL) OR
  (status='CANCELLED' AND completed_at IS NULL AND ended_at IS NOT NULL) OR
  (status='COMPLETED' AND accepted_at IS NOT NULL AND completed_at IS NOT NULL AND ended_at IS NOT NULL)),
 INDEX idx_trade_buyer(buyer_id,status,id),
 INDEX idx_trade_seller(seller_id,status,id),
 INDEX idx_trade_product_status(product_id,status,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS trade_status_history (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 trade_id BIGINT NOT NULL,
 from_status VARCHAR(24) NULL,
 to_status VARCHAR(24) NOT NULL,
 actor_id BIGINT NOT NULL,
 reason_code VARCHAR(40) NOT NULL,
 reason VARCHAR(255) NOT NULL,
 created_at TIMESTAMP(6) NOT NULL,
 CONSTRAINT fk_trade_history_trade FOREIGN KEY(trade_id) REFERENCES trades(id),
 CONSTRAINT fk_trade_history_actor FOREIGN KEY(actor_id) REFERENCES users(id),
 CONSTRAINT ck_trade_history_transition CHECK(
  (from_status IS NULL AND to_status='PENDING') OR
  (from_status='PENDING' AND to_status IN ('ACCEPTED','REJECTED','CANCELLED')) OR
  (from_status='ACCEPTED' AND to_status IN ('CANCELLED','COMPLETED'))),
 INDEX idx_trade_history(trade_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- The composite FK prevents a reservation from pointing to a trade for another product.
-- Legacy RESERVED rows, if any, keep NULL ownership and cannot be released by a guessed trade ID.
SET @reservation_column = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()
 AND TABLE_NAME='products' AND COLUMN_NAME='reserved_trade_id')=0,
 'ALTER TABLE products ADD COLUMN reserved_trade_id BIGINT NULL', 'SELECT 1');
PREPARE reservation_column_stmt FROM @reservation_column;
EXECUTE reservation_column_stmt;
DEALLOCATE PREPARE reservation_column_stmt;
SET @reservation_fk = IF((SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS WHERE CONSTRAINT_SCHEMA=DATABASE()
 AND TABLE_NAME='products' AND CONSTRAINT_NAME='fk_product_reservation')=0,
 'ALTER TABLE products ADD CONSTRAINT fk_product_reservation FOREIGN KEY(id,reserved_trade_id) REFERENCES trades(product_id,id)', 'SELECT 1');
PREPARE reservation_fk_stmt FROM @reservation_fk;
EXECUTE reservation_fk_stmt;
DEALLOCATE PREPARE reservation_fk_stmt;
