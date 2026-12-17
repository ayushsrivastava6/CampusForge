ALTER TABLE profile
    ADD COLUMN college_name VARCHAR(160) NOT NULL DEFAULT '',
    ADD COLUMN roll_number VARCHAR(50) NOT NULL DEFAULT '',
    ADD COLUMN academic_year VARCHAR(40) NOT NULL DEFAULT '',
    ADD COLUMN company_name VARCHAR(160) NOT NULL DEFAULT '',
    ADD COLUMN job_role VARCHAR(100) NOT NULL DEFAULT '',
    ADD COLUMN photo BYTEA,
    ADD COLUMN photo_version UUID,
    ADD CONSTRAINT profile_photo_has_version CHECK ((photo IS NULL) = (photo_version IS NULL));
