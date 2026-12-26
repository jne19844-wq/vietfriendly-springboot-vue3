-- Support both IMAGE and VIDEO for primary showcase & gallery items

ALTER TABLE user_photos
    ADD COLUMN media_type VARCHAR(16) NOT NULL DEFAULT 'IMAGE';

ALTER TABLE user_photos
    ADD COLUMN poster_url VARCHAR(500) NULL;
