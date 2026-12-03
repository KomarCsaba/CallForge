-- Platform administration: suspended workspaces, disabled accounts, feature flags, support tickets.

ALTER TABLE workspaces
    ADD COLUMN suspended_at     timestamptz,
    ADD COLUMN suspended_reason varchar(500);

ALTER TABLE users
    ADD COLUMN disabled_at     timestamptz,
    ADD COLUMN disabled_reason varchar(500);

-- Platform-wide defaults; a workspace may override any of them.
CREATE TABLE feature_flags (
    key          varchar(40)  PRIMARY KEY,
    enabled      boolean      NOT NULL,
    updated_at   timestamptz  NOT NULL,
    updated_by   uuid
);
INSERT INTO feature_flags (key, enabled, updated_at) VALUES
    ('AUTOMATIONS', true, now()),
    ('PROPOSALS', true, now()),
    ('EMAIL', true, now()),
    ('LEAD_DISCOVERY', true, now()),
    ('CLOUD_CALLING', true, now()),
    ('AI_ASSISTANT', true, now()),
    ('BILLING', true, now());

CREATE TABLE workspace_features (
    workspace_id uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    key          varchar(40)  NOT NULL REFERENCES feature_flags (key) ON DELETE CASCADE,
    enabled      boolean      NOT NULL,
    updated_at   timestamptz  NOT NULL,
    updated_by   uuid,
    PRIMARY KEY (workspace_id, key)
);

-- Problem reports, questions and abuse reports, handled by the platform operators.
CREATE TABLE support_tickets (
    id            uuid PRIMARY KEY,
    workspace_id  uuid REFERENCES workspaces (id) ON DELETE SET NULL,
    user_id       uuid         REFERENCES users (id) ON DELETE SET NULL,
    category      varchar(20)  NOT NULL CHECK (category IN ('BUG', 'QUESTION', 'FEEDBACK', 'ABUSE')),
    subject       varchar(200) NOT NULL,
    body          text         NOT NULL,
    page_url      varchar(500),
    status        varchar(20)  NOT NULL CHECK (status IN ('OPEN', 'IN_PROGRESS', 'RESOLVED')),
    operator_note text,
    created_at    timestamptz  NOT NULL,
    updated_at    timestamptz  NOT NULL,
    resolved_at   timestamptz
);
CREATE INDEX ix_support_tickets_status ON support_tickets (status, created_at DESC);
CREATE INDEX ix_support_tickets_user ON support_tickets (user_id, created_at DESC);

DO $$
DECLARE
    t text;
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'callforge_tenant') THEN
        FOREACH t IN ARRAY ARRAY['workspace_features', 'support_tickets'] LOOP
            EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
            EXECUTE format($p$CREATE POLICY tenant_isolation ON %I TO callforge_tenant
                             USING (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)
                             WITH CHECK (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)$p$, t);
            EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON %I TO callforge_tenant', t);
        END LOOP;
        GRANT SELECT ON feature_flags TO callforge_tenant;
    END IF;
END $$;
