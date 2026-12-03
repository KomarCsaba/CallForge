-- Automation: "when <trigger> and <conditions> then <actions>" rules, with a run history.

CREATE TABLE automation_rules (
    id              uuid PRIMARY KEY,
    workspace_id    uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    name            varchar(200) NOT NULL,
    description     varchar(1000),
    enabled         boolean      NOT NULL DEFAULT true,
    trigger_type    varchar(40)  NOT NULL,
    conditions      jsonb        NOT NULL DEFAULT '[]'::jsonb,
    actions         jsonb        NOT NULL,
    created_by      uuid         NOT NULL REFERENCES users (id),   -- actions run with this member's permissions
    run_count       int          NOT NULL DEFAULT 0,
    failure_count   int          NOT NULL DEFAULT 0,
    last_run_at     timestamptz,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0
);
CREATE INDEX ix_automation_rules_trigger ON automation_rules (workspace_id, trigger_type) WHERE enabled;

CREATE TABLE automation_runs (
    id              uuid PRIMARY KEY,
    workspace_id    uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    rule_id         uuid         NOT NULL REFERENCES automation_rules (id) ON DELETE CASCADE,
    trigger_type    varchar(40)  NOT NULL,
    event_key       varchar(120) NOT NULL,        -- one run per rule and triggering event (duplicate protection)
    subject_id      uuid,                         -- usually the lead; used for loop protection
    facts           jsonb        NOT NULL,
    status          varchar(20)  NOT NULL,        -- QUEUED, RUNNING, RETRYING, SUCCEEDED, FAILED, SKIPPED
    skip_reason     varchar(40),
    attempts        int          NOT NULL DEFAULT 0,
    next_attempt_at timestamptz,
    error           varchar(2000),
    result          jsonb,
    created_at      timestamptz  NOT NULL,
    started_at      timestamptz,
    finished_at     timestamptz,
    CONSTRAINT ux_automation_runs_event UNIQUE (rule_id, event_key)
);
CREATE INDEX ix_automation_runs_due ON automation_runs (next_attempt_at) WHERE status IN ('QUEUED', 'RETRYING');
CREATE INDEX ix_automation_runs_rule ON automation_runs (rule_id, created_at DESC);
CREATE INDEX ix_automation_runs_ws ON automation_runs (workspace_id, created_at DESC);
CREATE INDEX ix_automation_runs_subject ON automation_runs (rule_id, subject_id, created_at DESC);

DO $$
DECLARE
    t text;
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'callforge_tenant') THEN
        FOREACH t IN ARRAY ARRAY['automation_rules', 'automation_runs'] LOOP
            EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
            EXECUTE format($p$CREATE POLICY tenant_isolation ON %I TO callforge_tenant
                             USING (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)
                             WITH CHECK (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)$p$, t);
            EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON %I TO callforge_tenant', t);
        END LOOP;
    END IF;
END $$;
