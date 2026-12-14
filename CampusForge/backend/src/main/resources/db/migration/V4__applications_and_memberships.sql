ALTER TABLE role_opening ADD CONSTRAINT role_opening_project_identity UNIQUE (project_id, id);

CREATE TABLE project_application (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    applicant_id UUID NOT NULL REFERENCES app_user(id),
    role_opening_id UUID,
    pitch VARCHAR(1000) NOT NULL CHECK (btrim(pitch) <> ''),
    status VARCHAR(9) NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'WITHDRAWN')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (project_id, applicant_id),
    FOREIGN KEY (project_id, role_opening_id) REFERENCES role_opening(project_id, id)
);

CREATE INDEX application_inbox_order ON project_application (project_id, created_at DESC, id DESC);
CREATE INDEX applicant_history_order ON project_application (applicant_id, created_at DESC, id DESC);
CREATE INDEX application_role ON project_application (project_id, role_opening_id);

CREATE TABLE project_membership (
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES app_user(id),
    role VARCHAR(6) NOT NULL CHECK (role IN ('OWNER', 'MEMBER')),
    role_opening_id UUID,
    joined_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (project_id, user_id),
    CHECK (role <> 'OWNER' OR role_opening_id IS NULL),
    FOREIGN KEY (project_id, role_opening_id) REFERENCES role_opening(project_id, id)
);

CREATE UNIQUE INDEX project_single_owner ON project_membership (project_id) WHERE role = 'OWNER';
CREATE INDEX membership_role_slots ON project_membership (project_id, role_opening_id);

INSERT INTO project_membership (project_id, user_id, role, joined_at)
SELECT id, owner_id, 'OWNER', created_at FROM project;
