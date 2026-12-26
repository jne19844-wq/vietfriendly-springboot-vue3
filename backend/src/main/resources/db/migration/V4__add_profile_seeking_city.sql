-- Add preferred chat partner region/city to user_profiles

ALTER TABLE user_profiles
    ADD COLUMN seeking_city VARCHAR(64) NOT NULL DEFAULT 'ALL';
