-- CallForge core schema
-- Conventions: UUID primary keys, timestamptz (stored as UTC), numeric(14,2) for money,
-- every business table carries workspace_id for tenant isolation.

CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- ---------------------------------------------------------------------------
-- Identity
-- ---------------------------------------------------------------------------
CREATE TABLE users (
    id              uuid PRIMARY KEY,
    email           varchar(320) NOT NULL,
    password_hash   varchar(255) NOT NULL,
    full_name       varchar(200) NOT NULL,
    locale          varchar(10)  NOT NULL DEFAULT 'hu',
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0
);
CREATE UNIQUE INDEX ux_users_email ON users (lower(email));

-- ---------------------------------------------------------------------------
-- Workspace
-- ---------------------------------------------------------------------------
CREATE TABLE workspaces (
    id              uuid PRIMARY KEY,
    name            varchar(200) NOT NULL,
    default_region  char(2)      NOT NULL DEFAULT 'HU',
    currency        char(3)      NOT NULL DEFAULT 'HUF',
    timezone        varchar(64)  NOT NULL DEFAULT 'Europe/Budapest',
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0
);

CREATE TABLE workspace_members (
    workspace_id    uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    user_id         uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role            varchar(20)  NOT NULL CHECK (role IN ('OWNER', 'ADMIN', 'MANAGER', 'SALES_REP', 'VIEWER')),
    daily_call_goal integer,
    joined_at       timestamptz  NOT NULL,
    PRIMARY KEY (workspace_id, user_id)
);
CREATE INDEX ix_workspace_members_user ON workspace_members (user_id);

-- ---------------------------------------------------------------------------
-- Companies, contacts, phone numbers
-- ---------------------------------------------------------------------------
CREATE TABLE companies (
    id              uuid PRIMARY KEY,
    workspace_id    uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    name            varchar(300) NOT NULL,
    industry        varchar(150),
    size_category   varchar(20) CHECK (size_category IN ('MICRO', 'SMALL', 'MEDIUM', 'LARGE', 'ENTERPRISE')),
    website         varchar(500),
    city            varchar(150),
    country         char(2),
    address_line    varchar(300),
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0
);
CREATE INDEX ix_companies_workspace ON companies (workspace_id);
CREATE INDEX ix_companies_name_trgm ON companies USING gin (name gin_trgm_ops);

CREATE TABLE contacts (
    id              uuid PRIMARY KEY,
    workspace_id    uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    company_id      uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    full_name       varchar(200) NOT NULL,
    job_title       varchar(150),
    email           varchar(320),
    is_decision_maker boolean    NOT NULL DEFAULT false,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0
);
CREATE INDEX ix_contacts_company ON contacts (company_id);

-- Phone numbers belong to a company and optionally to a specific contact.
-- Many cold-calling lists only contain a company switchboard number.
CREATE TABLE phone_numbers (
    id              uuid PRIMARY KEY,
    workspace_id    uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    company_id      uuid         NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    contact_id      uuid         REFERENCES contacts (id) ON DELETE SET NULL,
    e164            varchar(20),
    raw_value       varchar(50)  NOT NULL,
    label           varchar(50),
    is_primary      boolean      NOT NULL DEFAULT false,
    is_valid        boolean      NOT NULL DEFAULT true,
    created_at      timestamptz  NOT NULL
);
CREATE INDEX ix_phone_numbers_company ON phone_numbers (company_id);
CREATE INDEX ix_phone_numbers_ws_e164 ON phone_numbers (workspace_id, e164);

-- ---------------------------------------------------------------------------
-- Leads
-- ---------------------------------------------------------------------------
CREATE TABLE leads (
    id                  uuid PRIMARY KEY,
    workspace_id        uuid          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    company_id          uuid          NOT NULL REFERENCES companies (id) ON DELETE CASCADE,
    primary_contact_id  uuid          REFERENCES contacts (id) ON DELETE SET NULL,
    owner_id            uuid          REFERENCES users (id) ON DELETE SET NULL,
    status              varchar(30)   NOT NULL,
    priority            smallint      NOT NULL DEFAULT 1 CHECK (priority BETWEEN 0 AND 3),
    estimated_value     numeric(14, 2),
    source              varchar(150),
    do_not_contact      boolean       NOT NULL DEFAULT false,
    notes               text,
    next_contact_at     timestamptz,
    last_contacted_at   timestamptz,
    archived_at         timestamptz,
    created_at          timestamptz   NOT NULL,
    updated_at          timestamptz   NOT NULL,
    version             bigint        NOT NULL DEFAULT 0,
    CONSTRAINT ux_leads_company UNIQUE (workspace_id, company_id)
);
CREATE INDEX ix_leads_ws_status ON leads (workspace_id, status) WHERE archived_at IS NULL;
CREATE INDEX ix_leads_ws_owner ON leads (workspace_id, owner_id);

CREATE TABLE lead_status_history (
    id              uuid PRIMARY KEY,
    workspace_id    uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    lead_id         uuid         NOT NULL REFERENCES leads (id) ON DELETE CASCADE,
    from_status     varchar(30),
    to_status       varchar(30)  NOT NULL,
    changed_by      uuid         REFERENCES users (id) ON DELETE SET NULL,
    changed_at      timestamptz  NOT NULL
);
CREATE INDEX ix_lead_status_history_lead ON lead_status_history (lead_id, changed_at);

-- Contact suppression list ("Ne keressük többet"). Checked on every claim.
CREATE TABLE suppression_entries (
    id              uuid PRIMARY KEY,
    workspace_id    uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    e164            varchar(20)  NOT NULL,
    reason          varchar(200),
    created_by      uuid         REFERENCES users (id) ON DELETE SET NULL,
    created_at      timestamptz  NOT NULL,
    CONSTRAINT ux_suppression UNIQUE (workspace_id, e164)
);

-- ---------------------------------------------------------------------------
-- Campaigns
-- ---------------------------------------------------------------------------
CREATE TABLE campaigns (
    id                  uuid PRIMARY KEY,
    workspace_id        uuid          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    name                varchar(200)  NOT NULL,
    description         text,
    offer_name          varchar(200),
    offer_value         numeric(14, 2),
    status              varchar(20)   NOT NULL CHECK (status IN ('DRAFT', 'ACTIVE', 'PAUSED', 'COMPLETED')),
    call_goal           integer,
    daily_call_goal     integer,
    revenue_goal        numeric(14, 2),
    max_attempts        integer       NOT NULL DEFAULT 3 CHECK (max_attempts BETWEEN 1 AND 20),
    retry_delay_business_days integer NOT NULL DEFAULT 2 CHECK (retry_delay_business_days BETWEEN 0 AND 60),
    created_by          uuid          REFERENCES users (id) ON DELETE SET NULL,
    created_at          timestamptz   NOT NULL,
    updated_at          timestamptz   NOT NULL,
    version             bigint        NOT NULL DEFAULT 0
);
CREATE INDEX ix_campaigns_ws ON campaigns (workspace_id, status);

CREATE TABLE campaign_members (
    campaign_id     uuid NOT NULL REFERENCES campaigns (id) ON DELETE CASCADE,
    user_id         uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    PRIMARY KEY (campaign_id, user_id)
);

-- ---------------------------------------------------------------------------
-- Calling
-- ---------------------------------------------------------------------------
CREATE TABLE call_outcomes (
    id                  uuid PRIMARY KEY,
    workspace_id        uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    code                varchar(40)  NOT NULL,
    label_hu            varchar(100) NOT NULL,
    label_en            varchar(100) NOT NULL,
    reached_contact     boolean      NOT NULL,   -- counts towards contact rate
    positive            boolean      NOT NULL,   -- counts towards qualification rate
    final               boolean      NOT NULL,   -- removes the lead from the campaign queue
    requires_callback   boolean      NOT NULL,
    suppress            boolean      NOT NULL,   -- adds the number to the suppression list
    invalid_number      boolean      NOT NULL,
    lead_status         varchar(30),             -- lead status to apply, if any
    hotkey              char(1),
    sort_order          integer      NOT NULL,
    active              boolean      NOT NULL DEFAULT true,
    CONSTRAINT ux_call_outcomes_code UNIQUE (workspace_id, code)
);

-- Queue of leads to call within a campaign. One row per (campaign, lead).
CREATE TABLE call_queue_items (
    id                  uuid PRIMARY KEY,
    workspace_id        uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    campaign_id         uuid         NOT NULL REFERENCES campaigns (id) ON DELETE CASCADE,
    lead_id             uuid         NOT NULL REFERENCES leads (id) ON DELETE CASCADE,
    status              varchar(20)  NOT NULL CHECK (status IN ('PENDING', 'IN_PROGRESS', 'DONE', 'EXHAUSTED', 'REMOVED')),
    attempts            integer      NOT NULL DEFAULT 0,
    assigned_to         uuid         REFERENCES users (id) ON DELETE SET NULL,
    next_attempt_at     timestamptz,
    locked_by           uuid         REFERENCES users (id) ON DELETE SET NULL,
    locked_until        timestamptz,
    last_outcome_id     uuid         REFERENCES call_outcomes (id) ON DELETE SET NULL,
    created_at          timestamptz  NOT NULL,
    updated_at          timestamptz  NOT NULL,
    CONSTRAINT ux_queue_campaign_lead UNIQUE (campaign_id, lead_id)
);
CREATE INDEX ix_queue_claim ON call_queue_items (campaign_id, status, next_attempt_at);
CREATE INDEX ix_queue_lock ON call_queue_items (locked_by) WHERE status = 'IN_PROGRESS';

CREATE TABLE call_sessions (
    id              uuid PRIMARY KEY,
    workspace_id    uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    campaign_id     uuid         NOT NULL REFERENCES campaigns (id) ON DELETE CASCADE,
    user_id         uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    started_at      timestamptz  NOT NULL,
    ended_at        timestamptz
);
CREATE INDEX ix_call_sessions_user ON call_sessions (user_id, started_at DESC);

CREATE TABLE calls (
    id                  uuid PRIMARY KEY,
    workspace_id        uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    session_id          uuid         REFERENCES call_sessions (id) ON DELETE SET NULL,
    campaign_id         uuid         REFERENCES campaigns (id) ON DELETE SET NULL,
    lead_id             uuid         NOT NULL REFERENCES leads (id) ON DELETE CASCADE,
    queue_item_id       uuid         REFERENCES call_queue_items (id) ON DELETE SET NULL,
    user_id             uuid         NOT NULL REFERENCES users (id),
    phone_e164          varchar(20),
    mode                varchar(10)  NOT NULL CHECK (mode IN ('NATIVE', 'CLOUD')),
    started_at          timestamptz  NOT NULL,
    ended_at            timestamptz,
    duration_seconds    integer,
    outcome_id          uuid         REFERENCES call_outcomes (id),
    notes               text,
    created_at          timestamptz  NOT NULL
);
CREATE INDEX ix_calls_ws_started ON calls (workspace_id, started_at);
CREATE INDEX ix_calls_campaign ON calls (campaign_id, started_at);
CREATE INDEX ix_calls_lead ON calls (lead_id, started_at DESC);
CREATE INDEX ix_calls_user ON calls (user_id, started_at);

-- ---------------------------------------------------------------------------
-- Follow-ups
-- ---------------------------------------------------------------------------
CREATE TABLE tasks (
    id              uuid PRIMARY KEY,
    workspace_id    uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    lead_id         uuid         REFERENCES leads (id) ON DELETE CASCADE,
    assigned_to     uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    type            varchar(20)  NOT NULL CHECK (type IN ('CALLBACK', 'FOLLOW_UP', 'TODO')),
    title           varchar(300) NOT NULL,
    due_at          timestamptz  NOT NULL,
    completed_at    timestamptz,
    source_call_id  uuid         REFERENCES calls (id) ON DELETE SET NULL,
    created_by      uuid         REFERENCES users (id) ON DELETE SET NULL,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,
    version         bigint       NOT NULL DEFAULT 0
);
CREATE INDEX ix_tasks_open ON tasks (workspace_id, assigned_to, due_at) WHERE completed_at IS NULL;
-- A call can schedule at most one callback task (idempotent event handling).
CREATE UNIQUE INDEX ux_tasks_source_call ON tasks (source_call_id) WHERE source_call_id IS NOT NULL;
