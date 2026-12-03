-- One row per AI assistant request: the daily quota per workspace and an audit trail of what was asked about
-- which lead. Prompts and answers are not stored.
CREATE TABLE ai_requests (
    id            uuid PRIMARY KEY,
    workspace_id  uuid        NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    user_id       uuid        NOT NULL REFERENCES users (id),
    task          varchar(40) NOT NULL,
    lead_id       uuid,
    status        varchar(20) NOT NULL,
    input_tokens  int,
    output_tokens int,
    created_at    timestamptz NOT NULL
);
CREATE INDEX ix_ai_requests_workspace_day ON ai_requests (workspace_id, created_at);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'callforge_tenant') THEN
        ALTER TABLE ai_requests ENABLE ROW LEVEL SECURITY;
        CREATE POLICY tenant_isolation ON ai_requests TO callforge_tenant
            USING (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)
            WITH CHECK (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid);
        GRANT SELECT, INSERT, UPDATE, DELETE ON ai_requests TO callforge_tenant;
    END IF;
END $$;
