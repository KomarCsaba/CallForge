-- Security: two-factor authentication, login throttling, audit log, row-level security.

-- ---------------------------------------------------------------------------
-- TOTP two-factor authentication
-- ---------------------------------------------------------------------------
ALTER TABLE users
    ADD COLUMN totp_secret         varchar(255),      -- AES-GCM encrypted, see SecretCipher
    ADD COLUMN totp_pending_secret varchar(255),      -- set during enrolment, until the first valid code
    ADD COLUMN totp_enabled_at     timestamptz,
    ADD COLUMN totp_last_step      bigint,            -- last accepted time step, prevents code replay
    ADD COLUMN password_changed_at timestamptz;

CREATE TABLE user_recovery_codes (
    id          uuid PRIMARY KEY,
    user_id     uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    code_hash   varchar(64) NOT NULL,              -- SHA-256 hex; codes are 10 random base32 characters
    used_at     timestamptz,
    created_at  timestamptz NOT NULL
);
CREATE INDEX ix_recovery_codes_user ON user_recovery_codes (user_id) WHERE used_at IS NULL;

-- ---------------------------------------------------------------------------
-- Failed login tracking (per normalised e-mail, whether or not the account exists)
-- ---------------------------------------------------------------------------
CREATE TABLE login_throttle (
    login_key         varchar(320) PRIMARY KEY,
    failures          int          NOT NULL,
    first_failure_at  timestamptz  NOT NULL,
    locked_until      timestamptz
);

-- ---------------------------------------------------------------------------
-- Audit log (append-only)
-- ---------------------------------------------------------------------------
CREATE TABLE audit_events (
    id           uuid PRIMARY KEY,
    workspace_id uuid REFERENCES workspaces (id) ON DELETE CASCADE,   -- null for account-level events
    actor_id     uuid,
    action       varchar(80)  NOT NULL,
    entity_type  varchar(40),
    entity_id    uuid,
    detail       jsonb,
    ip           varchar(64),
    user_agent   varchar(400),
    created_at   timestamptz  NOT NULL
);
CREATE INDEX ix_audit_ws_created ON audit_events (workspace_id, created_at DESC);
CREATE INDEX ix_audit_actor_created ON audit_events (actor_id, created_at DESC);

-- ---------------------------------------------------------------------------
-- Row-level security, a second isolation layer behind the application's own workspace filters.
--
-- Requests that act inside a workspace switch to the callforge_tenant role and set
-- app.workspace_id (see TenantAwareDataSource). Tenant tables then only show and accept rows of
-- that workspace, even if a query forgets its workspace filter. Background jobs, sign-up and
-- capability links run as the connection's own role (the table owner), which RLS does not
-- restrict. Workspace, membership, user and audit tables are not tenant-scoped this way: a
-- request legitimately reads the caller's memberships across workspaces.
-- ---------------------------------------------------------------------------
DO $$
DECLARE
    t text;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'callforge_tenant') THEN
        BEGIN
            CREATE ROLE callforge_tenant NOLOGIN;
        EXCEPTION WHEN insufficient_privilege THEN
            RAISE WARNING 'Cannot create role callforge_tenant; row-level security stays inactive';
            RETURN;
        END;
    END IF;
    BEGIN
        EXECUTE format('GRANT callforge_tenant TO %I', current_user);
    EXCEPTION WHEN insufficient_privilege THEN
        RAISE WARNING 'Cannot grant callforge_tenant to %; row-level security stays inactive', current_user;
    END;
    EXECUTE 'GRANT USAGE ON SCHEMA public TO callforge_tenant';
    EXECUTE 'GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO callforge_tenant';
    EXECUTE 'GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO callforge_tenant';
    EXECUTE 'ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO callforge_tenant';
    EXECUTE 'ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO callforge_tenant';

    FOR t IN
        SELECT c.table_name FROM information_schema.columns c
        JOIN information_schema.tables tb ON tb.table_schema = c.table_schema AND tb.table_name = c.table_name
        WHERE c.table_schema = 'public' AND c.column_name = 'workspace_id' AND tb.table_type = 'BASE TABLE'
          AND c.table_name NOT IN ('workspace_members', 'audit_events')
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('DROP POLICY IF EXISTS tenant_isolation ON %I', t);
        EXECUTE format($p$CREATE POLICY tenant_isolation ON %I TO callforge_tenant
                         USING (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)
                         WITH CHECK (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)$p$, t);
    END LOOP;
END $$;
