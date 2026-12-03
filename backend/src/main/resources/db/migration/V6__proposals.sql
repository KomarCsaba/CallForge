-- Proposals: drafts with line items, immutable sent versions, a public link for the customer,
-- version-bound acceptance and an event log.

CREATE TABLE proposal_branding (
    workspace_id     uuid PRIMARY KEY REFERENCES workspaces (id) ON DELETE CASCADE,
    company_name     text,
    address          text,
    tax_number       text,
    email            text,
    phone            text,
    website          text,
    accent_color     text,
    footer_text      text,
    default_terms    text,
    default_vat_rate numeric(5, 2) NOT NULL DEFAULT 27,
    updated_at       timestamptz   NOT NULL
);

CREATE TABLE proposal_numbers (
    workspace_id uuid    NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    year         integer NOT NULL,
    last_number  integer NOT NULL,
    PRIMARY KEY (workspace_id, year)
);

CREATE TABLE proposals (
    id              uuid PRIMARY KEY,
    workspace_id    uuid        NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    number          text        NOT NULL,
    lead_id         uuid        NOT NULL REFERENCES leads (id) ON DELETE CASCADE,
    deal_id         uuid        REFERENCES deals (id) ON DELETE SET NULL,
    title           text        NOT NULL,
    status          text        NOT NULL CHECK (status IN ('DRAFT', 'SENT', 'VIEWED', 'ACCEPTED', 'REJECTED')),
    currency        char(3)     NOT NULL,
    locale          text        NOT NULL,
    draft           jsonb       NOT NULL,
    net_total       numeric(14, 2) NOT NULL DEFAULT 0,
    gross_total     numeric(14, 2) NOT NULL DEFAULT 0,
    current_version integer     NOT NULL DEFAULT 0,
    public_token    text        NOT NULL UNIQUE,
    owner_id        uuid        REFERENCES users (id) ON DELETE SET NULL,
    sent_at         timestamptz,
    viewed_at       timestamptz,
    decided_at      timestamptz,
    decided_version integer,
    decision_name   text,
    decision_note   text,
    created_at      timestamptz NOT NULL,
    updated_at      timestamptz NOT NULL,
    version         bigint      NOT NULL DEFAULT 0,
    UNIQUE (workspace_id, number)
);
CREATE INDEX ix_proposals_workspace ON proposals (workspace_id, created_at DESC);
CREATE INDEX ix_proposals_lead ON proposals (lead_id);

CREATE TABLE proposal_versions (
    id           uuid PRIMARY KEY,
    proposal_id  uuid          NOT NULL REFERENCES proposals (id) ON DELETE CASCADE,
    workspace_id uuid          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    version_no   integer       NOT NULL,
    snapshot     jsonb         NOT NULL,
    net_total    numeric(14, 2) NOT NULL,
    gross_total  numeric(14, 2) NOT NULL,
    created_by   uuid,
    created_at   timestamptz   NOT NULL,
    UNIQUE (proposal_id, version_no)
);

CREATE TABLE proposal_events (
    id           uuid PRIMARY KEY,
    proposal_id  uuid        NOT NULL REFERENCES proposals (id) ON DELETE CASCADE,
    workspace_id uuid        NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    type         text        NOT NULL,
    version_no   integer,
    actor_id     uuid,
    detail       text,
    ip_address   text,
    user_agent   text,
    created_at   timestamptz NOT NULL
);
CREATE INDEX ix_proposal_events ON proposal_events (proposal_id, created_at);
