-- Billing: one subscription per workspace, mirrored from Stripe by webhooks.
CREATE TABLE subscriptions (
    workspace_id           uuid PRIMARY KEY REFERENCES workspaces (id) ON DELETE CASCADE,
    plan                   varchar(20)  NOT NULL CHECK (plan IN ('FREE', 'PRO', 'TEAM')),
    status                 varchar(20)  NOT NULL CHECK (status IN ('NONE', 'TRIALING', 'ACTIVE', 'PAST_DUE', 'CANCELED', 'INCOMPLETE')),
    stripe_customer_id     varchar(100) UNIQUE,
    stripe_subscription_id varchar(100) UNIQUE,
    trial_ends_at          timestamptz,
    current_period_end     timestamptz,
    cancel_at_period_end   boolean      NOT NULL DEFAULT false,
    trial_used             boolean      NOT NULL DEFAULT false,
    last_event_at          timestamptz,                -- creation time of the last applied Stripe event (ordering)
    updated_at             timestamptz  NOT NULL
);

-- Processed webhook events, so a redelivered event is applied once.
CREATE TABLE billing_events (
    id           varchar(100) PRIMARY KEY,
    type         varchar(100) NOT NULL,
    workspace_id uuid,
    received_at  timestamptz  NOT NULL
);

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'callforge_tenant') THEN
        ALTER TABLE subscriptions ENABLE ROW LEVEL SECURITY;
        CREATE POLICY tenant_isolation ON subscriptions TO callforge_tenant
            USING (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)
            WITH CHECK (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid);
        GRANT SELECT, INSERT, UPDATE, DELETE ON subscriptions TO callforge_tenant;
        -- Webhooks are processed without a tenant; workspace members may only read their own events.
        ALTER TABLE billing_events ENABLE ROW LEVEL SECURITY;
        CREATE POLICY tenant_isolation ON billing_events TO callforge_tenant
            USING (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid);
        GRANT SELECT ON billing_events TO callforge_tenant;
    END IF;
END $$;
