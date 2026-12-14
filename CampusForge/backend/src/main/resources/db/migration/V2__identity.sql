CREATE TABLE app_user (
    id UUID PRIMARY KEY,
    email VARCHAR(254) NOT NULL UNIQUE,
    password_hash TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE profile (
    user_id UUID PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
    display_name VARCHAR(80) NOT NULL DEFAULT '',
    bio VARCHAR(500) NOT NULL DEFAULT '',
    availability VARCHAR(120) NOT NULL DEFAULT '',
    interests VARCHAR(250) NOT NULL DEFAULT ''
);

CREATE TABLE skill (
    id UUID PRIMARY KEY,
    normalized_name VARCHAR(50) NOT NULL UNIQUE
);

CREATE TABLE profile_skill (
    profile_id UUID NOT NULL REFERENCES profile(user_id) ON DELETE CASCADE,
    skill_id UUID NOT NULL REFERENCES skill(id),
    PRIMARY KEY (profile_id, skill_id)
);
