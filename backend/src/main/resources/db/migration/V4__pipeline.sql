-- Sales pipeline: customizable stages and deals that follow a lead from first interest to signed contract.

CREATE TABLE pipelines (
    id           uuid PRIMARY KEY,
    workspace_id uuid        NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    name         text        NOT NULL,
    is_default   boolean     NOT NULL DEFAULT false,
    created_at   timestamptz NOT NULL,
    version      bigint      NOT NULL DEFAULT 0
);
CREATE INDEX ix_pipelines_workspace ON pipelines (workspace_id);
CREATE UNIQUE INDEX ux_pipelines_default ON pipelines (workspace_id) WHERE is_default;

CREATE TABLE pipeline_stages (
    id           uuid PRIMARY KEY,
    pipeline_id  uuid    NOT NULL REFERENCES pipelines (id) ON DELETE CASCADE,
    workspace_id uuid    NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    name         text    NOT NULL,
    kind         text    NOT NULL CHECK (kind IN ('OPEN', 'WON', 'LOST')),
    probability  integer NOT NULL CHECK (probability BETWEEN 0 AND 100),
    sort_order   integer NOT NULL
);
CREATE INDEX ix_stages_pipeline ON pipeline_stages (pipeline_id, sort_order);

CREATE TABLE deals (
    id                  uuid PRIMARY KEY,
    workspace_id        uuid          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    pipeline_id         uuid          NOT NULL REFERENCES pipelines (id),
    stage_id            uuid          NOT NULL REFERENCES pipeline_stages (id),
    lead_id             uuid          NOT NULL REFERENCES leads (id) ON DELETE CASCADE,
    contact_id          uuid          REFERENCES contacts (id) ON DELETE SET NULL,
    campaign_id         uuid          REFERENCES campaigns (id) ON DELETE SET NULL,
    owner_id            uuid          REFERENCES users (id) ON DELETE SET NULL,
    title               text          NOT NULL,
    value               numeric(14, 2),
    currency            char(3)       NOT NULL,
    probability         integer CHECK (probability BETWEEN 0 AND 100),
    expected_close_date date,
    status              text          NOT NULL CHECK (status IN ('OPEN', 'WON', 'LOST')),
    won_at              timestamptz,
    lost_at             timestamptz,
    lost_reason         text,
    collected_revenue   numeric(14, 2) NOT NULL DEFAULT 0,
    notes               text,
    position            double precision NOT NULL DEFAULT 0,
    source_call_id      uuid,
    created_by          uuid,
    created_at          timestamptz   NOT NULL,
    updated_at          timestamptz   NOT NULL,
    version             bigint        NOT NULL DEFAULT 0
);
CREATE INDEX ix_deals_board ON deals (workspace_id, pipeline_id, stage_id, position);
CREATE INDEX ix_deals_lead ON deals (lead_id);
CREATE UNIQUE INDEX ux_deals_source_call ON deals (source_call_id) WHERE source_call_id IS NOT NULL;

CREATE TABLE deal_stage_history (
    id            uuid PRIMARY KEY,
    workspace_id  uuid        NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    deal_id       uuid        NOT NULL REFERENCES deals (id) ON DELETE CASCADE,
    from_stage_id uuid,
    to_stage_id   uuid        NOT NULL,
    changed_by    uuid,
    changed_at    timestamptz NOT NULL
);
CREATE INDEX ix_deal_history_deal ON deal_stage_history (deal_id, changed_at);

-- Default pipeline for workspaces created before this migration.
WITH p AS (
    INSERT INTO pipelines (id, workspace_id, name, is_default, created_at)
    SELECT gen_random_uuid(), w.id, 'Sales', true, now() FROM workspaces w
    RETURNING id, workspace_id
)
INSERT INTO pipeline_stages (id, pipeline_id, workspace_id, name, kind, probability, sort_order)
SELECT gen_random_uuid(), p.id, p.workspace_id, s.name, s.kind, s.probability, s.sort_order
  FROM p CROSS JOIN (VALUES ('Érdeklődő', 'OPEN', 10, 10), ('Tárgyalás', 'OPEN', 30, 20),
                            ('Ajánlat', 'OPEN', 60, 30), ('Megnyert', 'WON', 100, 40),
                            ('Elveszett', 'LOST', 0, 50)) AS s (name, kind, probability, sort_order);
