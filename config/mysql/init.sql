-- ==============================================================
-- Server Sentinel - MySQL Database Initialization Script
-- ==============================================================

CREATE DATABASE IF NOT EXISTS `server_sentinel` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE `server_sentinel`;

-- 1. Bang danh muc chi tieu (Expense Categories)
CREATE TABLE IF NOT EXISTS `expense_categories` (
    `id` VARCHAR(64) NOT NULL,
    `name` VARCHAR(128) NOT NULL,
    `color` VARCHAR(32) DEFAULT '#6366f1',
    `icon` VARCHAR(64) DEFAULT 'tag',
    `budget_limit` DOUBLE NOT NULL DEFAULT 0,
    `is_default` BOOLEAN DEFAULT FALSE,
    PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 2. Bang giao dich chi tieu (Expense Transactions)
CREATE TABLE IF NOT EXISTS `expense_transactions` (
    `id` VARCHAR(64) NOT NULL,
    `amount` DOUBLE NOT NULL,
    `type` VARCHAR(16) NOT NULL DEFAULT 'EXPENSE',
    `category_id` VARCHAR(64),
    `category_name` VARCHAR(128),
    `date` VARCHAR(32) NOT NULL,
    `description` VARCHAR(512) NOT NULL,
    `source` VARCHAR(32) DEFAULT 'MANUAL',
    `account_number` VARCHAR(64),
    `email_message_id` VARCHAR(256),
    `created_at` BIGINT DEFAULT 0,
    PRIMARY KEY (`id`),
    INDEX `idx_tx_date` (`date`),
    INDEX `idx_tx_category` (`category_id`),
    INDEX `idx_tx_email_msg_id` (`email_message_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 3. Bang cau hinh doc mail MB Bank (Expense Settings)
CREATE TABLE IF NOT EXISTS `expense_settings` (
    `id` BIGINT NOT NULL DEFAULT 1,
    `email_account` VARCHAR(256),
    `email_password` VARCHAR(256),
    `imap_host` VARCHAR(128) DEFAULT 'imap.gmail.com',
    `imap_port` INT DEFAULT 993,
    `imap_ssl` BOOLEAN DEFAULT TRUE,
    `sender_filter` VARCHAR(128) DEFAULT 'mbbank.com.vn',
    `subject_filter` VARCHAR(256) DEFAULT '',
    `auto_sync_enabled` BOOLEAN DEFAULT FALSE,
    `sync_interval_minutes` INT DEFAULT 15,
    `last_sync_time` VARCHAR(32),
    `last_sync_status` VARCHAR(32) DEFAULT 'NONE',
    `last_sync_error` VARCHAR(512),
    `total_synced_count` INT DEFAULT 0,
    PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 4. Du lieu danh muc mau ban dau
INSERT INTO `expense_categories` (`id`, `name`, `color`, `icon`, `budget_limit`, `is_default`) VALUES
('food', 'Ăn uống', '#f43f5e', 'utensils', 3000000.0, TRUE),
('shopping', 'Mua sắm', '#ec4899', 'shopping-bag', 1500000.0, TRUE),
('housing', 'Nhà cửa & Hóa đơn', '#8b5cf6', 'home', 2500000.0, TRUE),
('transport', 'Di chuyển', '#3b82f6', 'truck', 1000000.0, TRUE),
('entertainment', 'Giải trí', '#06b6d4', 'sparkles', 1000000.0, TRUE),
('health', 'Sức khỏe', '#10b981', 'heart', 500000.0, TRUE),
('savings', 'Tiết kiệm & Đầu tư', '#f59e0b', 'trending-up', 2000000.0, TRUE),
('other', 'Khác', '#64748b', 'tag', 1000000.0, TRUE)
ON DUPLICATE KEY UPDATE `name`=VALUES(`name`);

-- 5. Bang chia se duong dan tep tin / thu muc (Shared Links)
CREATE TABLE IF NOT EXISTS `shared_links` (
    `token` VARCHAR(64) NOT NULL,
    `target_path` VARCHAR(1024) NOT NULL,
    `is_directory` BOOLEAN NOT NULL DEFAULT FALSE,
    `allow_upload` BOOLEAN NOT NULL DEFAULT FALSE,
    `title` VARCHAR(256),
    `expires_at` BIGINT NULL,
    `download_count` INT NOT NULL DEFAULT 0,
    `upload_count` INT NOT NULL DEFAULT 0,
    `created_at` BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (`token`),
    INDEX `idx_shared_target_path` (`target_path`(255))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 6. Bang thong ke luot truy cap & request theo ngay (Traffic Daily Stats)
CREATE TABLE IF NOT EXISTS `traffic_daily_stats` (
    `date` VARCHAR(16) NOT NULL,
    `page_visits` BIGINT NOT NULL DEFAULT 0,
    `total_requests` BIGINT NOT NULL DEFAULT 0,
    `unique_visitors` BIGINT NOT NULL DEFAULT 0,
    `success_2xx` BIGINT NOT NULL DEFAULT 0,
    `error_4xx` BIGINT NOT NULL DEFAULT 0,
    `error_5xx` BIGINT NOT NULL DEFAULT 0,
    `total_latency_ms` BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (`date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
