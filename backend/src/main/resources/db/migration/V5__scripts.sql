-- Call scripts: versioned, branching conversation guides with dynamic variables, plus an objection library.

CREATE TABLE scripts (
    id              uuid PRIMARY KEY,
    workspace_id    uuid        NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    name            text        NOT NULL,
    description     text,
    current_version integer     NOT NULL,
    archived_at     timestamptz,
    created_by      uuid,
    created_at      timestamptz NOT NULL,
    updated_at      timestamptz NOT NULL,
    version         bigint      NOT NULL DEFAULT 0
);
CREATE INDEX ix_scripts_workspace ON scripts (workspace_id);

-- Immutable snapshots; editing a script appends a version.
CREATE TABLE script_versions (
    id           uuid PRIMARY KEY,
    script_id    uuid        NOT NULL REFERENCES scripts (id) ON DELETE CASCADE,
    workspace_id uuid        NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    version_no   integer     NOT NULL,
    content      jsonb       NOT NULL,
    change_note  text,
    created_by   uuid,
    created_at   timestamptz NOT NULL,
    UNIQUE (script_id, version_no)
);

CREATE TABLE campaign_scripts (
    campaign_id  uuid PRIMARY KEY REFERENCES campaigns (id) ON DELETE CASCADE,
    workspace_id uuid NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    script_id    uuid NOT NULL REFERENCES scripts (id) ON DELETE CASCADE
);

-- Which script version was in use for each call, for per-version performance.
CREATE TABLE script_call_stats (
    call_id         uuid PRIMARY KEY,
    workspace_id    uuid        NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    script_id       uuid        NOT NULL REFERENCES scripts (id) ON DELETE CASCADE,
    version_no      integer     NOT NULL,
    reached_contact boolean     NOT NULL,
    positive        boolean     NOT NULL,
    completed_at    timestamptz NOT NULL
);
CREATE INDEX ix_script_stats_script ON script_call_stats (script_id, version_no);

CREATE TABLE objections (
    id           uuid PRIMARY KEY,
    workspace_id uuid        NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    objection    text        NOT NULL,
    response     text        NOT NULL,
    category     text,
    sort_order   integer     NOT NULL DEFAULT 0,
    created_at   timestamptz NOT NULL,
    updated_at   timestamptz NOT NULL
);
CREATE INDEX ix_objections_workspace ON objections (workspace_id, sort_order);
