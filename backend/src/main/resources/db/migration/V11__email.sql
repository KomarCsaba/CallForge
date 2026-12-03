-- E-mail: personal sales e-mail through each user's own Gmail or Outlook account.

CREATE TABLE email_accounts (
    id               uuid PRIMARY KEY,
    workspace_id     uuid         NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    user_id          uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    provider         varchar(20)  NOT NULL CHECK (provider IN ('GMAIL', 'OUTLOOK', 'DEV')),
    address          varchar(320) NOT NULL,
    access_token     text,                       -- AES-GCM encrypted (SecretCipher)
    refresh_token    text,                       -- AES-GCM encrypted
    token_expires_at timestamptz,
    status           varchar(20)  NOT NULL CHECK (status IN ('CONNECTED', 'ERROR')),
    last_error       varchar(1000),
    last_synced_at   timestamptz,
    created_at       timestamptz  NOT NULL,
    CONSTRAINT ux_email_accounts_user UNIQUE (workspace_id, user_id)
);

CREATE TABLE email_templates (
    id           uuid PRIMARY KEY,
    workspace_id uuid          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    name         varchar(200)  NOT NULL,
    subject      varchar(300)  NOT NULL,
    body         text          NOT NULL,
    created_by   uuid          NOT NULL,
    created_at   timestamptz   NOT NULL,
    updated_at   timestamptz   NOT NULL
);
CREATE INDEX ix_email_templates_ws ON email_templates (workspace_id, name);

CREATE TABLE email_messages (
    id                  uuid PRIMARY KEY,
    workspace_id        uuid          NOT NULL REFERENCES workspaces (id) ON DELETE CASCADE,
    lead_id             uuid          NOT NULL REFERENCES leads (id) ON DELETE CASCADE,
    user_id             uuid          NOT NULL,
    account_id          uuid          REFERENCES email_accounts (id) ON DELETE SET NULL,
    direction           varchar(10)   NOT NULL CHECK (direction IN ('OUTBOUND', 'INBOUND')),
    from_address        varchar(320),
    to_address          varchar(320)  NOT NULL,
    subject             varchar(300)  NOT NULL,
    body                text          NOT NULL,
    status              varchar(20)   NOT NULL CHECK (status IN ('SCHEDULED', 'SENDING', 'SENT', 'FAILED', 'CANCELLED', 'RECEIVED')),
    scheduled_at        timestamptz,
    sent_at             timestamptz,
    stop_on_reply       boolean       NOT NULL DEFAULT true,
    provider_message_id varchar(300),
    thread_id           varchar(300),
    error               varchar(1000),
    cancel_reason       varchar(40),
    created_at          timestamptz   NOT NULL
);
CREATE INDEX ix_email_messages_lead ON email_messages (lead_id, created_at DESC);
CREATE INDEX ix_email_messages_due ON email_messages (scheduled_at) WHERE status = 'SCHEDULED';
CREATE INDEX ix_email_messages_thread ON email_messages (account_id, thread_id) WHERE thread_id IS NOT NULL;
CREATE UNIQUE INDEX ux_email_messages_inbound ON email_messages (account_id, provider_message_id)
    WHERE direction = 'INBOUND';

DO $$
DECLARE
    t text;
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'callforge_tenant') THEN
        FOREACH t IN ARRAY ARRAY['email_accounts', 'email_templates', 'email_messages'] LOOP
            EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
            EXECUTE format($p$CREATE POLICY tenant_isolation ON %I TO callforge_tenant
                             USING (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)
                             WITH CHECK (workspace_id = nullif(current_setting('app.workspace_id', true), '')::uuid)$p$, t);
            EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON %I TO callforge_tenant', t);
        END LOOP;
    END IF;
END $$;
