-- VietFriendly MySQL 8.0 Schema (UTF8MB4 for Vietnamese, Chinese, Korean & English)
CREATE DATABASE IF NOT EXISTS vietfriendly
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE vietfriendly;

CREATE TABLE IF NOT EXISTS users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    email VARCHAR(190) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    phone_vn VARCHAR(32) NULL,
    phone_verified TINYINT(1) NOT NULL DEFAULT 0,
    role VARCHAR(20) NOT NULL DEFAULT 'USER',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    tier VARCHAR(20) NOT NULL DEFAULT 'FREE',
    vip_expires_at DATETIME NULL,
    boost_expires_at DATETIME NULL,
    stealth_online TINYINT(1) NOT NULL DEFAULT 0,
    stealth_reg_date TINYINT(1) NOT NULL DEFAULT 0,
    stealth_footprint TINYINT(1) NOT NULL DEFAULT 0,
    last_online_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_users_status_tier_online (status, tier, last_online_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS user_profiles (
    user_id BIGINT PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    nickname VARCHAR(64) NOT NULL,
    birth_date DATE NOT NULL,
    gender VARCHAR(24) NOT NULL,
    seeking VARCHAR(64) NOT NULL DEFAULT 'FEMALE',
    seeking_city VARCHAR(64) NOT NULL DEFAULT 'ALL',
    identity_tag VARCHAR(24) NOT NULL DEFAULT 'LOCAL',
    city VARCHAR(64) NOT NULL DEFAULT 'Ho Chi Minh City',
    district VARCHAR(64) NULL,
    hometown_city VARCHAR(64) NULL,
    height_cm INT NULL,
    weight_kg INT NULL,
    education VARCHAR(64) NULL,
    has_children TINYINT(1) NOT NULL DEFAULT 0,
    languages VARCHAR(128) NOT NULL DEFAULT 'vi',
    occupation VARCHAR(128) NULL,
    bio VARCHAR(1000) NOT NULL DEFAULT '',
    is_face_verified TINYINT(1) NOT NULL DEFAULT 0,
    voice_intro_url VARCHAR(500) NULL,
    voice_intro_text VARCHAR(500) NULL,
    voice_duration_sec INT NOT NULL DEFAULT 0,
    avatar_url VARCHAR(500) NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT fk_profile_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    INDEX idx_profile_city_gender (city, gender, identity_tag, is_face_verified)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS user_photos (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    url VARCHAR(500) NOT NULL,
    media_type VARCHAR(16) NOT NULL DEFAULT 'IMAGE',
    poster_url VARCHAR(500) NULL,
    is_primary TINYINT(1) NOT NULL DEFAULT 0,
    moderation_status VARCHAR(20) NOT NULL DEFAULT 'APPROVED',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_photo_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    INDEX idx_photos_user (user_id, is_primary)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS conversations (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_a_id BIGINT NOT NULL,
    user_b_id BIGINT NOT NULL,
    mutual_rounds INT NOT NULL DEFAULT 0,
    has_risk_warning TINYINT(1) NOT NULL DEFAULT 0,
    risk_warning_type VARCHAR(64) NULL,
    last_message_preview VARCHAR(300) NULL,
    last_sender_id BIGINT NULL,
    last_sender_vip TINYINT(1) NOT NULL DEFAULT 0,
    last_message_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_conv_pair (user_a_id, user_b_id),
    INDEX idx_conv_user_a (user_a_id, last_sender_vip, last_message_at),
    INDEX idx_conv_user_b (user_b_id, last_sender_vip, last_message_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS messages (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    conversation_id BIGINT NOT NULL,
    sender_id BIGINT NOT NULL,
    receiver_id BIGINT NOT NULL,
    content TEXT NOT NULL,
    media_url VARCHAR(500) NULL,
    media_expires_at DATETIME NULL,
    sender_was_vip TINYINT(1) NOT NULL DEFAULT 0,
    risk_flag VARCHAR(64) NULL,
    read_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_msg_conv FOREIGN KEY (conversation_id) REFERENCES conversations(id) ON DELETE CASCADE,
    INDEX idx_msg_conv_time (conversation_id, created_at),
    INDEX idx_msg_receiver_unread (receiver_id, read_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS user_interactions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    actor_id BIGINT NOT NULL,
    target_id BIGINT NOT NULL,
    interaction_type VARCHAR(24) NOT NULL,
    expires_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_actor_target_type (actor_id, target_id, interaction_type),
    INDEX idx_interaction_target (target_id, interaction_type, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS private_notes (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    actor_id BIGINT NOT NULL,
    target_id BIGINT NOT NULL,
    note_text VARCHAR(500) NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_note_pair (actor_id, target_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS subscriptions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    plan_id VARCHAR(32) NOT NULL,
    channel VARCHAR(32) NOT NULL,
    amount_usd DECIMAL(10,2) NOT NULL,
    status VARCHAR(24) NOT NULL,
    starts_at DATETIME NOT NULL,
    ends_at DATETIME NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_sub_user (user_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS moderation_reports (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    reporter_id BIGINT NULL,
    reported_user_id BIGINT NOT NULL,
    category VARCHAR(32) NOT NULL,
    details VARCHAR(1000) NULL,
    evidence_message_id BIGINT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'OPEN',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_reports_status (status, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS system_configs (
    config_key VARCHAR(64) PRIMARY KEY,
    config_value VARCHAR(255) NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;


CREATE TABLE IF NOT EXISTS payment_transactions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    external_event_id VARCHAR(128) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL,
    plan_id VARCHAR(32) NOT NULL,
    channel VARCHAR(32) NOT NULL,
    amount_usd DECIMAL(10,2) NOT NULL,
    currency VARCHAR(12) NOT NULL DEFAULT 'USD',
    status VARCHAR(24) NOT NULL,
    raw_payload TEXT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_pay_tx_user (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS face_verification_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    selfie_url VARCHAR(500) NOT NULL,
    primary_photo_url VARCHAR(500) NULL,
    liveness_score DOUBLE NOT NULL,
    similarity_score DOUBLE NOT NULL,
    passed TINYINT(1) NOT NULL DEFAULT 0,
    provider VARCHAR(32) NOT NULL DEFAULT 'LOCAL_BIOMETRIC_HASH',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_face_log_user (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
