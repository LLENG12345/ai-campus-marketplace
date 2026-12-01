-- Run after 001. Preserve users and logs; never enable automatic schema updates.
CREATE TABLE IF NOT EXISTS categories (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 name VARCHAR(40) NOT NULL,
 enabled BOOLEAN NOT NULL DEFAULT TRUE,
 sort_order INT NOT NULL DEFAULT 0,
 CONSTRAINT uk_categories_name UNIQUE(name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE IF NOT EXISTS uploaded_files (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 owner_id BIGINT NOT NULL,
 storage_key VARCHAR(100) NOT NULL,
 content_type VARCHAR(40) NOT NULL,
 byte_size BIGINT NOT NULL,
 deleted BOOLEAN NOT NULL DEFAULT FALSE,
 created_at TIMESTAMP(6) NOT NULL,
 CONSTRAINT uk_files_key UNIQUE(storage_key),
 CONSTRAINT fk_files_owner FOREIGN KEY(owner_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
-- Idempotent column addition for existing first-round installations.
SET @avatar_sql = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='users' AND COLUMN_NAME='avatar_file_id')=0,
 'ALTER TABLE users ADD COLUMN avatar_file_id BIGINT NULL, ADD CONSTRAINT fk_users_avatar FOREIGN KEY(avatar_file_id) REFERENCES uploaded_files(id)', 'SELECT 1');
PREPARE avatar_stmt FROM @avatar_sql;
EXECUTE avatar_stmt;
DEALLOCATE PREPARE avatar_stmt;
CREATE TABLE IF NOT EXISTS products (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 seller_id BIGINT NOT NULL,
 category_id BIGINT NOT NULL,
 title VARCHAR(100) NOT NULL,
 description VARCHAR(5000) NOT NULL,
 price DECIMAL(10,2) NOT NULL,
 original_price DECIMAL(10,2) NULL,
 item_condition VARCHAR(24) NOT NULL,
 location VARCHAR(100) NOT NULL,
 status VARCHAR(24) NOT NULL,
 deleted BOOLEAN NOT NULL DEFAULT FALSE,
 version BIGINT NOT NULL DEFAULT 0,
 created_at TIMESTAMP(6) NOT NULL,
 updated_at TIMESTAMP(6) NOT NULL,
 CONSTRAINT fk_products_seller FOREIGN KEY(seller_id) REFERENCES users(id),
 CONSTRAINT fk_products_category FOREIGN KEY(category_id) REFERENCES categories(id),
 CONSTRAINT ck_products_price CHECK(price>=0 AND (original_price IS NULL OR original_price>=0)),
 CONSTRAINT ck_products_status CHECK(status IN ('DRAFT','ON_SALE','RESERVED','SOLD','OFF_SHELF','BLOCKED')),
 CONSTRAINT ck_products_condition CHECK(item_condition IN ('NEW','LIKE_NEW','GOOD','USED')),
 INDEX idx_products_public(status,deleted,id),
 INDEX idx_products_category(category_id,status,deleted,id),
 INDEX idx_products_seller(seller_id,deleted,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE IF NOT EXISTS product_images (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 product_id BIGINT NOT NULL,
 file_id BIGINT NOT NULL,
 sort_order INT NOT NULL,
 CONSTRAINT fk_images_product FOREIGN KEY(product_id) REFERENCES products(id),
 CONSTRAINT fk_images_file FOREIGN KEY(file_id) REFERENCES uploaded_files(id),
 CONSTRAINT uk_images_file UNIQUE(file_id),
 INDEX idx_images_product(product_id,sort_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
INSERT INTO categories(name,sort_order) VALUES
 ('教材书籍',10),('数码电子',20),('生活用品',30),('服饰鞋包',40),('运动用品',50),
 ('学习办公',60),('美妆个护',70),('交通出行',80),('文娱用品',90),('其他闲置',100)
ON DUPLICATE KEY UPDATE name=VALUES(name);
