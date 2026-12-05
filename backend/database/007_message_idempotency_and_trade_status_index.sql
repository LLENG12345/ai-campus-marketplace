-- Follow 006. Preserve all rows and leave previously delivered 001-006 unchanged.
-- DDL implicitly commits in MySQL. Run once in a maintenance window before deploying
-- code that scopes message client IDs per sender. Replaying this migration is safe.
SET @message_client_columns = (SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX)
 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE()
 AND TABLE_NAME='private_messages' AND INDEX_NAME='uk_private_message_client');
SET @message_client_upgrade = IF(@message_client_columns='conversation_id,client_id',
 'ALTER TABLE private_messages DROP INDEX uk_private_message_client, ADD CONSTRAINT uk_private_message_client UNIQUE(conversation_id,sender_id,client_id)',
 'SELECT 1');
PREPARE message_client_upgrade_stmt FROM @message_client_upgrade;
EXECUTE message_client_upgrade_stmt;
DEALLOCATE PREPARE message_client_upgrade_stmt;

SET @trade_status_idx = IF((SELECT COUNT(*) FROM information_schema.STATISTICS
 WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='trades' AND INDEX_NAME='idx_trade_status')=0,
 'CREATE INDEX idx_trade_status ON trades(status,id)', 'SELECT 1');
PREPARE trade_status_idx_stmt FROM @trade_status_idx;
EXECUTE trade_status_idx_stmt;
DEALLOCATE PREPARE trade_status_idx_stmt;
