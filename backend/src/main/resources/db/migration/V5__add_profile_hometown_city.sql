-- Add user hometown / registered city for dialect-aware colloquial chat translation

ALTER TABLE user_profiles
    ADD COLUMN hometown_city VARCHAR(64) NULL;
