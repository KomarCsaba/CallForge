-- Lead discovery: searches in business directories, their results, and website checks.

-- Every search is recorded: which source, what was asked, by whom and when (data source register).
CREATE TABLE discovery_searches (
    id           uuid PRIMARY KEY,
    workspace_id uuid          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    user_id      uuid          NOT NULL,
    source       varchar(40)   NOT NULL,
    criteria     jsonb         NOT NULL,
    result_count int           NOT NULL DEFAULT 0,
    created_at   timestamptz   NOT NULL
);
CREATE INDEX ix_discovery_searches_ws ON discovery_searches (workspace_id, created_at DESC);

CREATE TABLE discovery_results (
    id               uuid PRIMARY KEY,
    workspace_id     uuid          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    search_id        uuid          NOT NULL REFERENCES discovery_searches (id) ON DELETE CASCADE,
    source           varchar(40)   NOT NULL,
    external_id      varchar(300)  NOT NULL,
    name             varchar(300)  NOT NULL,
    category         varchar(200),
    address          varchar(500),
    city             varchar(150),
    country          char(2),
    phone            varchar(50),
    website          varchar(500),
    existing_lead_id uuid,                        -- an existing lead with the same phone, domain or name + city
    imported_lead_id uuid,
    fetched_at       timestamptz   NOT NULL
);
CREATE INDEX ix_discovery_results_search ON discovery_results (search_id);

-- Website analyses, shared by discovery results and leads of the workspace (keyed by domain).
CREATE TABLE website_checks (
    id            uuid PRIMARY KEY,
    workspace_id  uuid          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    domain        varchar(255)  NOT NULL,
    url           varchar(500)  NOT NULL,
    status        varchar(20)   NOT NULL CHECK (status IN ('PENDING', 'RUNNING', 'DONE')),
    score         int,
    result        jsonb,
    requested_at  timestamptz   NOT NULL,
    checked_at    timestamptz,
    CONSTRAINT ux_website_checks_domain UNIQUE (workspace_id, domain)
);
CREATE INDEX ix_website_checks_pending ON website_checks (requested_at) WHERE status = 'PENDING';

DO $$
DECLARE
    t text;
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'callforge_tenant') THEN
        FOREACH t IN ARRAY ARRAY['discovery_searches', 'discovery_results', 'website_checks'] LOOP
            EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
            EXECUTE format($p$CREATE POLICY tenant_isolation ON %I TO callforge_tenant
                             USING (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)
                             WITH CHECK (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)$p$, t);
            EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON %I TO callforge_tenant', t);
        END LOOP;
    END IF;
END $$;
