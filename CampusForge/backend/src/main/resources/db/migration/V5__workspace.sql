CREATE TABLE workspace_task (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    assignee_id UUID,
    title VARCHAR(120) NOT NULL CHECK (btrim(title) <> ''),
    description VARCHAR(2000) NOT NULL DEFAULT '',
    status VARCHAR(11) NOT NULL CHECK (status IN ('TODO', 'IN_PROGRESS', 'DONE')),
    position BIGINT GENERATED ALWAYS AS IDENTITY,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (project_id, assignee_id) REFERENCES project_membership(project_id, user_id)
);

CREATE INDEX workspace_task_board ON workspace_task (project_id, status, position);

CREATE TABLE workspace_message (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    sender_id UUID NOT NULL,
    body VARCHAR(2000) NOT NULL CHECK (btrim(body) <> ''),
    position BIGINT GENERATED ALWAYS AS IDENTITY,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    FOREIGN KEY (project_id, sender_id) REFERENCES project_membership(project_id, user_id)
);

CREATE INDEX workspace_message_order ON workspace_message (project_id, position);
CREATE INDEX workspace_message_rate ON workspace_message (project_id, sender_id, created_at DESC);
