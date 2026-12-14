CREATE TABLE notification (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    recipient_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    actor_id UUID NOT NULL REFERENCES app_user(id),
    application_id UUID NOT NULL REFERENCES project_application(id) ON DELETE CASCADE,
    type VARCHAR(24) NOT NULL CHECK (type IN (
        'APPLICATION_RECEIVED', 'APPLICATION_WITHDRAWN', 'APPLICATION_ACCEPTED',
        'APPLICATION_REJECTED', 'TEAM_MEMBER_JOINED'
    )),
    read_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (recipient_id, application_id, type),
    CHECK (recipient_id <> actor_id)
);

CREATE INDEX notification_recipient_feed ON notification (recipient_id, created_at DESC, id DESC);
CREATE INDEX notification_recipient_unread ON notification (recipient_id, created_at DESC, id DESC)
    WHERE read_at IS NULL;
