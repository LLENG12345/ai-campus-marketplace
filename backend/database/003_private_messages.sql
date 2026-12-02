-- Apply after 001 and 002. No accounts, fixtures or existing data are changed.
CREATE TABLE IF NOT EXISTS private_conversations (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    low_user_id BIGINT NOT NULL,
    high_user_id BIGINT NOT NULL,
    low_read_id BIGINT NOT NULL DEFAULT 0,
    high_read_id BIGINT NOT NULL DEFAULT 0,
    last_message_id BIGINT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    CONSTRAINT uk_private_conversation_pair UNIQUE (low_user_id, high_user_id),
    CONSTRAINT ck_private_conversation_pair CHECK (low_user_id < high_user_id),
    CONSTRAINT fk_private_conversation_low FOREIGN KEY (low_user_id) REFERENCES users(id),
    CONSTRAINT fk_private_conversation_high FOREIGN KEY (high_user_id) REFERENCES users(id),
    INDEX idx_private_low_inbox (low_user_id, last_message_id),
    INDEX idx_private_high_inbox (high_user_id, last_message_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS private_messages (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    conversation_id BIGINT NOT NULL,
    sender_id BIGINT NOT NULL,
    content VARCHAR(2000) NOT NULL,
    client_id VARCHAR(64) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL,
    CONSTRAINT fk_private_message_conversation FOREIGN KEY (conversation_id) REFERENCES private_conversations(id),
    CONSTRAINT fk_private_message_sender FOREIGN KEY (sender_id) REFERENCES users(id),
    CONSTRAINT uk_private_message_client UNIQUE (conversation_id, client_id),
    INDEX idx_private_message_history (conversation_id, id, sender_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
