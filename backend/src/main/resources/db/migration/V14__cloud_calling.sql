-- Cloud calling: the telephony provider's call id and what it reported about the call.
ALTER TABLE calls ADD COLUMN provider_call_sid varchar(64);
ALTER TABLE calls ADD COLUMN provider_status varchar(20);
ALTER TABLE calls ADD COLUMN provider_duration_seconds int;
CREATE UNIQUE INDEX ux_calls_provider_call_sid ON calls (provider_call_sid) WHERE provider_call_sid IS NOT NULL;
