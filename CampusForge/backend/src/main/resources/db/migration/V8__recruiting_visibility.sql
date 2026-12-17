ALTER TABLE profile ADD COLUMN recruiting_visible BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX profile_recruiting_visible ON profile (user_id) WHERE recruiting_visible;
