-- Composite indexes for ThaiFriendly-style cursor browsing (online / new / specs) and 7-day chat media cleanup

CREATE INDEX idx_users_status_online_id
    ON users (status, last_online_at, id);

CREATE INDEX idx_users_status_created_id
    ON users (status, created_at, id);

CREATE INDEX idx_profile_specs_filter
    ON user_profiles (city, gender, has_children, height_cm, weight_kg);

CREATE INDEX idx_msg_media_expiry
    ON messages (media_expires_at);
