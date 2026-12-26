CREATE TABLE social_identities (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    provider VARCHAR(12) NOT NULL,
    subject_hash VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    CONSTRAINT uk_social_subject UNIQUE (provider, subject_hash),
    CONSTRAINT uk_social_owner UNIQUE (provider, user_id),
    CONSTRAINT fk_social_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
