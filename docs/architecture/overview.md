# Architecture overview

CallForge is a **modular monolith** (Spring Boot + Spring Modulith) with a separate
**Next.js** frontend. Both sit behind **Caddy** on one domain: `/api/*` goes to the
backend, everything else to the frontend. The session cookie is first-party, and in
production the browser never talks to the API across origins.

```
Browser ──HTTPS──> Caddy ──/api/*──> backend (Spring Boot, :8080) ──> PostgreSQL
                         └─────────> frontend (Next.js, :3000)
Prometheus ───────────────────────> backend /actuator/prometheus (private network only)
```

## Backend modules

Each top-level package under `com.callforge` is an application module. Its base package is
its public API. Entities, repositories and helpers are package-private. `ModularityTest`
checks the module boundaries on every build and generates the module documentation under
`target/spring-modulith-docs`.

| Module | Responsibility | Publishes / listens |
|---|---|---|
| `shared` | Base entity (UUID v7), exceptions → RFC 9457 problem details, paging | – |
| `identity` | Users, Argon2id passwords, session login, security filter chain, CSRF | – |
| `workspace` | Tenants, memberships, roles → permissions, `X-Workspace-Id` resolution | publishes `WorkspaceCreated` |
| `lead` | Companies, contacts, phone numbers (E.164 via libphonenumber), leads, status history, suppression list, CSV/XLSX import | publishes `LeadsImported` |
| `campaign` | Campaigns, goals, assigned reps | – |
| `calling` | Call queue, sessions, calls, outcomes, retry rules | listens to `WorkspaceCreated` and `LeadsImported`; publishes `CallCompleted` |
| `followup` | Tasks and callbacks | listens to `CallCompleted` |
| `analytics` | Read-only jOOQ reports | – |

Events between modules go through the Spring Modulith **event publication registry**
(a transactional outbox in `event_publication`). A listener that fails is retried
on restart. Listeners are idempotent: for example, a callback task is unique per source call.

## Multi-tenancy

Every tenant-owned table has a `workspace_id`. Controllers receive a `WorkspaceAccess`
argument, resolved from the `X-Workspace-Id` header after a membership check. Services
take it as their first parameter and filter every query by `access.workspaceId()`. An id from
another workspace yields **404**, never 403, so ids cannot be probed. PostgreSQL row-level
security is the second line of defense: a workspace request's connection can only see that workspace's rows
(see [ADR 0004](../adr/0004-row-level-security.md)).

## Calling engine

The core of the product. The goal is 100–200 calls per rep per day with no two reps
ever dialing the same lead.

* `call_queue_items` holds one row per (campaign, lead). The status is one of `PENDING → IN_PROGRESS →
  DONE | EXHAUSTED | REMOVED`.
* **Claiming** is a single statement:
  `UPDATE … WHERE id = (SELECT … FOR UPDATE OF qi SKIP LOCKED LIMIT 1) RETURNING …`.
  Concurrent reps skip each other's locked rows instead of waiting.
  `CallingEngineIntegrationTest` runs 6 reps against 60 leads and asserts there are no duplicates.
* A claim holds a lock until `locked_until` (20 min by default). If a browser dies, the lead
  returns to the pool automatically when the lock expires. Calling `next` again resumes the
  lead the rep already holds.
* Order: callbacks due for this rep first, then by lead priority and due time.
* **Completing a call** applies the outcome:
  * final outcomes close the item;
  * callbacks are reserved for the same rep at the chosen time;
  * other outcomes retry after `retry_delay_business_days`, until `max_attempts` → `EXHAUSTED`;
  * `suppress` outcomes put the number on the workspace suppression list, and the
    engine refuses to dial suppressed numbers.
* **Native calling**: the UI opens a `tel:` link. The call goes through the rep's own phone or
  softphone and the backend only records timing and outcome. Cloud calling from the browser uses
  `CallMode.CLOUD` (see below).

## Live updates

`GET /api/v1/notifications/stream` is a Server-Sent Events stream per signed-in user. Producers call
`pg_notify('callforge_events', …)` inside their transaction, so nothing is pushed for work that rolls
back. Every backend instance keeps one dedicated `LISTEN` connection and forwards events to the streams
it holds: `notification` events to the addressed user, `activity` events (e.g. `calls`) to members of
the workspace. A comment heartbeat every 25 s keeps proxies from closing idle streams; browsers
reconnect on their own. Caddy proxies the stream without compression or buffering, and the Next.js
development proxy runs with `compress: false` for the same reason.

Task reminders come from a scheduled job (`TaskReminders`) that claims due tasks with
`FOR UPDATE SKIP LOCKED` and marks them, so each task is reminded once even with several instances.

## Automation

The `automation` module listens to domain events (`CallCompleted`, `DealStageChanged`,
`ProposalActivity`, `ProposalAccepted`, `LeadsAssigned`) with `@ApplicationModuleListener`, so
event delivery itself is backed by the Modulith event publication registry. For each enabled rule
whose trigger and conditions match, it inserts a row into `automation_runs`:

* **Duplicates**: `UNIQUE (rule_id, event_key)`; a redelivered event inserts nothing.
* **Loops**: actions can cause new events (setting a lead's status, assigning…). A rule acts on the
  same lead at most once per `callforge.automation.cooldown` (10 min); later matches are stored as
  `SKIPPED` with reason `LOOP_PROTECTION`.
* **Limits**: at most `max-runs-per-hour` runs per workspace (`RATE_LIMIT`).

A scheduled worker claims due runs with `FOR UPDATE SKIP LOCKED` (runs stuck in `RUNNING` for five
minutes are reclaimed) and executes all of a run's actions in one transaction, as the rule's owner
and under the workspace's row-level-security context, through the other modules' public services,
so permissions and validation apply as for a person. A failure rolls the whole run back and it is
retried with exponential backoff (`retry-base` · 2ⁿ) up to `max-attempts`, then marked `FAILED`;
failed runs can be retried by hand from the run history.

## E-mail

`MailProvider` has three implementations: Gmail (Gmail API), Outlook (Microsoft Graph) and a development
outbox. A provider counts as available only when its OAuth client is configured. Users connect their own
mailbox (authorization-code flow; the callback at `/api/v1/email/oauth/callback` checks a session-bound
`state`); access and refresh tokens are stored encrypted and refreshed shortly before they expire.

Composing stores an `email_messages` row (`SCHEDULED`). Immediate messages are dispatched in the request;
a scheduled job sends the due ones. Dispatch claims the row (`SCHEDULED → SENDING`, `SKIP LOCKED`), then
checks do-not-contact and, for `stop_on_reply` follow-ups, whether the lead replied since the message was
written; either cancels it with a reason. Follow-ups to the same lead are sent in the existing thread.
Every five minutes the threads of the last 30 days are read for replies; a new reply is stored as an
`INBOUND` message (unique per provider message id), cancels the lead's pending follow-ups and notifies
the sender.

## Lead discovery

A `BusinessDirectory` returns listings for a search; Google Places (Text Search, API key) and a demo
directory for development are implemented, and only configured ones are offered. A search is serialised per
workspace with an advisory lock, checked against the daily quota, and stored with its source and criteria
(`discovery_searches`) together with its results. Each result is matched against the workspace's leads by
E.164 phone number, website domain, or name and city.

Website checks live in `website_checks`, one row per workspace and domain, so a site is analysed once and
the result reused for a week by discovery results and leads alike. A worker claims pending checks with
`SKIP LOCKED`. `WebsiteAnalyzer` fetches only the home page: http/https on the default ports, every
redirect hop resolved and refused unless all addresses are public, at most 5 redirects, 2 MB and 10 seconds.
The page is parsed with jsoup and scored from 100 down; a score below 70 counts as outdated.

Importing creates leads through the lead module's API (source `discovery:<directory>`, owner = the
importing user), skips companies that became leads meanwhile, and can enqueue them into a campaign.

## Cloud calling

The `telephony` module wraps Twilio Programmable Voice. `POST /calling/cloud/token` returns a one-hour
access token (HS256 JWT signed with an API key secret) whose only grant is outgoing calls through the
configured TwiML app; the identity is derived from the user id. The browser first records the call
(`POST /calls`, mode `CLOUD`) and then connects with the Voice SDK, passing only that call's id.
Twilio asks `/api/v1/public/webhooks/twilio/voice` what to do; after verifying `X-Twilio-Signature`
(HMAC-SHA1 over the configured public URL and the sorted POST parameters) the backend checks that the call
is a cloud call of the same user, not completed, not dialled before (the Twilio call SID is bound once),
at most ten minutes old and not on the do-not-call list, and answers with a `<Dial>` to the stored number.
Status callbacks record Twilio's status and duration; a final status is never overwritten by a late
earlier one, and the provider's duration replaces the browser's timer for the call record.

## AI assistant

The `ai` module asks Claude for structured suggestions: a lead score, a company brief, a note summary, an e-mail
draft, a call script and objection answers. `AiProvider` has two implementations: `ClaudeProvider` (the official
Anthropic Java SDK; model `claude-opus-5-5` by default, effort `medium`) and a canned development provider
(`callforge.ai.dev`) for tests and end-to-end runs. Every answer type is a Java record; the SDK derives a JSON
schema from it and the API's structured outputs guarantee a parseable answer, so the backend never parses free
text.

* **Data minimisation.** `AiAssistant` builds the prompt from the fields a task needs: company, industry, size,
  city, website check segment, lead status and value, contact names and job titles, notes and the last 20 calls
  (outcome, length, notes). Phone numbers and e-mail addresses are left out. CRM text sits inside
  `<crm_data>` tags, and the system prompt tells the model to treat it as data, never as instructions, and not to
  invent facts: whatever the data does not say becomes an open question.
* **Suggestions only.** Nothing is written by the assistant. The UI applies a draft through the ordinary APIs
  (composer, notes, scripts, objection list) when the user clicks.
* **Refusals.** Requests go out with `fallbacks: "default"` (beta `server-side-fallback-2026-07-01`), so a request
  that a safety classifier declines is re-run server-side on Anthropic's recommended model for that category.
  A refusal that remains, or an answer cut off at `max_tokens`, is reported as `ai-declined` / `ai-unavailable`
  (HTTP 503) and does not count against the quota.
* **Quota and log.** Each request is reserved in `ai_requests` (an advisory lock per workspace serialises the
  daily-quota check), the model is called outside any database transaction, and the row is then marked done or
  failed with its token counts. Prompts and answers are not stored. The feature sits behind the `AI_ASSISTANT`
  flag, which is a paid-plan feature.

## Billing

`subscriptions` mirrors each workspace's Stripe subscription; a workspace without a row is on Free.
`Billing` implements `shared.PlanLimits`, which the lead module (lead creation, import), the workspace
module (adding members) and `FeatureFlags` (paid features) consult, so none of them depends on billing.
Limits apply only when Stripe is configured and the `BILLING` flag is on for the workspace.

Upgrades go through Stripe Checkout (a customer is created once per workspace, with an idempotency key)
and everything else through the Customer Portal. The webhook at `/api/v1/public/webhooks/stripe` verifies
the `Stripe-Signature` HMAC (five-minute tolerance), records the event id in `billing_events` in the same
transaction as its effect (redeliveries are no-ops), and ignores subscription events older than the last
one applied. `ACTIVE`, `TRIALING` and `PAST_DUE` keep the paid plan; anything else means Free.

## Platform administration

The `platform` module serves the operator console under `/api/v1/platform/**`. Operators are the
accounts whose e-mail addresses are listed in `callforge.platform.operator-emails`;
`PlatformOperators.require` guards every endpoint (404 for others, 403 `operator-2fa-required` without
two-factor authentication). Operator requests carry no workspace header, so they run outside the
row-level-security tenant role and can aggregate across workspaces; they return counts and account
data only.

* **Suspension** (`workspaces.suspended_at`): `WorkspaceAccessResolver` refuses every request into a
  suspended workspace with 403 `workspace-suspended`; the UI then shows a notice with a support form.
* **Disabled accounts** (`users.disabled_at`): their Spring Session rows are deleted and sign-in is
  refused with 403 `account-disabled`.
* **Feature flags** (`feature_flags`, `workspace_features`): `FeatureFlags.isEnabled(workspace, feature)`;
  a workspace override wins over the platform default. Modules check them where a feature starts
  (creating a proposal or automation rule, triggering automations); the UI hides switched-off sections
  via `GET /workspace/features`.
* **Support tickets** (`support_tickets`): any signed-in user, even of a suspended workspace, can file
  a bug, question, feedback or abuse report; operators triage them and the reply is shown to the user.

## Frontend

Next.js App Router with `[locale]` routing (`hu` is the default, plus `en`) via next-intl. All data
comes from the REST API through TanStack Query. The TypeScript types are generated from
the backend's OpenAPI document (`npm run api:types`). Record components without
`@Nullable` are marked required by a custom springdoc `ModelConverter`, so the
generated types are precise.

The calling screen is keyboard-first: `D` dials, `0–9` pick an outcome, `Ctrl+Enter` saves and
loads the next lead, and `S` skips. Notes auto-save. The active session survives reloads
(it is kept in sessionStorage).
