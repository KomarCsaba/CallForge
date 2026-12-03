# ADR 0004 – PostgreSQL row-level security as a second isolation layer

**Status:** accepted

## Context
Every repository query filters by `workspace_id` (see docs/architecture/overview.md). One forgotten filter in a native
query, a jOOQ report or a new endpoint would leak another tenant's data. We want the database itself
to refuse that, without making background work (queue maintenance, event listeners, sign-up,
customer-facing capability links) tenant-aware.

## Decision
* `V7__security.sql` creates the `callforge_tenant` role and enables RLS on every table that has a
  `workspace_id` column (except `workspace_members`, which a request reads across workspaces to list
  the caller's memberships, and `audit_events`, which holds account-level rows without a workspace).
  The policy allows rows where `workspace_id = current_setting('app.workspace_id')`, for reads and writes.
* `WorkspaceAccessResolver` sets `TenantContext` once it has verified membership.
  `TenantAwareDataSource` applies it on every connection checkout, in one statement:
  `set_config('role', 'callforge_tenant')` plus `set_config('app.workspace_id', …)` inside a workspace
  request, and `role = none` otherwise. Pooled connections therefore never carry a stale tenant.
* Without a tenant context the connection runs as its login role, the table owner, which RLS does
  not restrict. That is the explicit "system context".
* `ComplianceIntegrationTest.everyTenantTableHasRowLevelSecurity` fails when a new table with a
  `workspace_id` column has no policy; add it in the migration that creates the table.

## Consequences
* One extra round trip per transaction inside workspace requests.
* Work that leaves the request thread (e.g. a streamed response) must carry the context over with
  `TenantContext.callAs`, or it runs in system context and relies on its own filters.
* If the database user may not create or switch to the role (some managed databases), the migration
  logs a warning and the application runs without this layer; startup logs it as well.
