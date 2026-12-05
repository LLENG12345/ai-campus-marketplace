-- Follow 005. Add null-safe initial-history and reservation-state guards without rewriting 005.
SET @history_guard = IF((SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA=DATABASE() AND TABLE_NAME='trade_status_history' AND CONSTRAINT_NAME='ck_trade_history_start')=0,
 'ALTER TABLE trade_status_history ADD CONSTRAINT ck_trade_history_start CHECK(from_status IS NOT NULL OR to_status=''PENDING'')', 'SELECT 1');
PREPARE history_guard_stmt FROM @history_guard;
EXECUTE history_guard_stmt;
DEALLOCATE PREPARE history_guard_stmt;
SET @reservation_guard = IF((SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
 WHERE CONSTRAINT_SCHEMA=DATABASE() AND TABLE_NAME='products' AND CONSTRAINT_NAME='ck_product_reservation_state')=0,
 'ALTER TABLE products ADD CONSTRAINT ck_product_reservation_state CHECK(reserved_trade_id IS NULL OR status IN (''RESERVED'',''BLOCKED''))', 'SELECT 1');
PREPARE reservation_guard_stmt FROM @reservation_guard;
EXECUTE reservation_guard_stmt;
DEALLOCATE PREPARE reservation_guard_stmt;
