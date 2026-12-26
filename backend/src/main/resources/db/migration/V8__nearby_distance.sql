-- Opt-in, short-lived grid cells only. Existing users start with sharing off.
ALTER TABLE users ADD COLUMN nearby_lat_cell INT NULL;
ALTER TABLE users ADD COLUMN nearby_lon_cell INT NULL;
ALTER TABLE users ADD COLUMN nearby_until BIGINT NULL;
CREATE INDEX idx_users_nearby_until ON users (nearby_until);
