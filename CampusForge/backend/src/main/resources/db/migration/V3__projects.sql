CREATE TABLE project (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL REFERENCES app_user(id),
    title VARCHAR(120) NOT NULL CHECK (btrim(title) <> ''),
    description VARCHAR(3000) NOT NULL CHECK (btrim(description) <> ''),
    capacity INTEGER NOT NULL CHECK (capacity BETWEEN 1 AND 50),
    status VARCHAR(8) NOT NULL CHECK (status IN ('DRAFT', 'OPEN', 'CLOSED', 'ARCHIVED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX project_discovery_order ON project (created_at DESC, id DESC) WHERE status = 'OPEN';
CREATE INDEX project_owner_order ON project (owner_id, created_at DESC, id DESC);

CREATE TABLE project_skill (
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    skill_id UUID NOT NULL REFERENCES skill(id),
    PRIMARY KEY (project_id, skill_id)
);

CREATE INDEX project_skill_lookup ON project_skill (skill_id, project_id);

CREATE TABLE role_opening (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    title VARCHAR(80) NOT NULL CHECK (btrim(title) <> ''),
    normalized_title TEXT NOT NULL,
    slots INTEGER NOT NULL CHECK (slots BETWEEN 1 AND 49)
);

CREATE UNIQUE INDEX role_opening_title ON role_opening (project_id, normalized_title);
