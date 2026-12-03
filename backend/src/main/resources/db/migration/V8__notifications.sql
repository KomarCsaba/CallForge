-- In-app notifications, delivered live over SSE (PostgreSQL LISTEN/NOTIFY fans them out to every instance).

CREATE TABLE notifications (
    id           uuid PRIMARY KEY,
    workspace_id uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    user_id      uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    type         varchar(40)  NOT NULL,
    params       jsonb        NOT NULL DEFAULT '{}'::jsonb,   -- rendered by the client in the user's language
    link         varchar(300),
    entity_type  varchar(40),
    entity_id    uuid,
    dedupe_key   varchar(120),                               -- e.g. one reminder per task
    read_at      timestamptz,
    created_at   timestamptz  NOT NULL
);
CREATE INDEX ix_notifications_user ON notifications (user_id, created_at DESC);
CREATE INDEX ix_notifications_unread ON notifications (user_id) WHERE read_at IS NULL;
CREATE UNIQUE INDEX ux_notifications_dedupe ON notifications (user_id, dedupe_key) WHERE dedupe_key IS NOT NULL;

ALTER TABLE tasks ADD COLUMN reminded_at timestamptz;
CREATE INDEX ix_tasks_reminder ON tasks (due_at) WHERE completed_at IS NULL AND reminded_at IS NULL;

-- Same tenant policy as V7 for the new table.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'callforge_tenant') THEN
        ALTER TABLE notifications ENABLE ROW LEVEL SECURITY;
        CREATE POLICY tenant_isolation ON notifications TO callforge_tenant
            USING (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)
            WITH CHECK (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid);
        GRANT SELECT, INSERT, UPDATE, DELETE ON notifications TO callforge_tenant;
    END IF;
END $$;
