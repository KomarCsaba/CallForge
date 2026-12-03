# CallForge

A multi-tenant cold-calling CRM for small sales teams, built for **100–200 calls per rep per day**.
You import a lead list, put it in a campaign and start a calling session. CallForge serves the next
lead, dials it on your own phone (`tel:`), records the outcome with one keystroke,
schedules callbacks and retries, and reports contact and conversion rates.

The UI is in Hungarian and English and works on desktop and mobile.

## Features (current)

| Area | What works |
|---|---|
| **Accounts & teams** | Sign-up creates a workspace. Members have roles (owner, admin, manager, sales rep, viewer) with a permission matrix and per-rep daily call goals. Profile language. |
| **Security & compliance** | TOTP two-factor authentication with recovery codes, account lockout and rate limits, password change that signs out other sessions, PostgreSQL row-level security, an audit log, and a full CSV/ZIP data export. See [SECURITY.md](SECURITY.md). |
| **Leads** | Companies, contacts and multiple phone numbers (normalised to E.164). Status, priority, owner, estimated value, notes and status history. Server-side search, filter, sort and paging. Bulk assign, status change, archive and add-to-campaign. |
| **Import** | CSV, TSV or XLSX upload (up to 20,000 rows) with delimiter and encoding detection. Columns are mapped automatically from Hungarian or English headers. Duplicates are detected by phone number and company name. Optionally adds the leads straight to a campaign. Errors can be downloaded as CSV. |
| **Campaigns** | Offer, goals, retry rules (max attempts, retry delay in business days), assigned reps, status. Queue statistics and analytics: funnel, outcome breakdown and a best-time-to-call heatmap. |
| **Calling engine** | Concurrent-safe queue (PostgreSQL `SKIP LOCKED`) with automatic lock expiry, resume after reload, skip, callbacks reserved for the rep, and business-day retries. A configurable outcome set with hotkeys. A "do not call" suppression list. A keyboard-first calling screen. |
| **Cloud calling** | With Twilio configured, reps can also call from the browser (button or `B`) with mute and hang-up; the backend issues short-lived Voice access tokens, decides what is dialled (only the number of the call the rep started, once, never a do-not-call number) and records the real talk time from Twilio's status callbacks. Both webhooks are verified with Twilio's request signature. The `tel:` workflow stays available. |
| **Follow-ups** | A callback outcome creates a task automatically. The task board shows overdue, today and upcoming tasks, and the lead page shows its tasks. |
| **Pipeline** | Deals on a drag-and-drop Kanban board with configurable stages and win probabilities. A positive call outcome opens a deal automatically; won and lost deals update the lead status. Weighted pipeline value and 30-day win totals. |
| **Script library** | Branching call scripts with variables (`{{company}}`, `{{contact}}` …), immutable versions, one script per campaign, shown step by step in the calling screen with an objection-handling list. |
| **Proposals** | Line items with per-line discount and mixed VAT rates, live totals, numbering per workspace (`CF-2026-0001`). Sending freezes an immutable version and renders a PDF (with your branding). The customer opens a public link, downloads the PDF and accepts or declines a specific version; acceptance closes the linked deal as won. Every view and decision is logged. |
| **Notifications** | In-app notifications for assigned tasks and leads, task reminders shortly before they are due, proposal views and decisions, and new workspace memberships. Delivered live over Server-Sent Events (fanned out across instances with PostgreSQL `LISTEN/NOTIFY`), which also refresh open dashboards when a colleague logs a call. |
| **Automation** | Rules of the form *when* (call completed, deal moved, proposal opened/accepted/declined, lead assigned) *if* (conditions on outcome, stage, owner, value…) *then* (create task, set status or priority, add to campaign, notify). Runs are queued in PostgreSQL and executed by a `SKIP LOCKED` worker with retries and exponential backoff, a full run history with manual retry, duplicate protection per event, a per-lead cooldown against loops and an hourly cap per workspace. Ready-made templates. |
| **E-mail** | Each user connects their own Gmail (Gmail API) or Outlook (Microsoft Graph) mailbox with OAuth 2.0; tokens are stored encrypted. Write to a lead from its card with workspace templates (`{{firstName}}`, `{{company}}`…), send now or schedule follow-ups, and see the full history per lead. Replies are picked up every five minutes; a reply or a do-not-contact flag stops pending follow-ups, and the sender is notified. Without OAuth credentials the providers are simply not offered. |
| **Lead discovery** | Search a business directory (Google Places) by keywords, industry and city. Companies that are already leads are recognised by phone number, website domain or name and city. Each website can be analysed (reachability, HTTPS, mobile readiness, certificate, speed, outdated jQuery, old copyright year, Flash) to segment results into *no website*, *outdated*, *unreachable* and *fine*. Selected results become leads with their source recorded, optionally straight into a campaign. Every search is logged with its source and criteria, with a daily quota per workspace. The website check is also on each lead's page. Without an API key the directory is not offered. |
| **AI assistant** | Claude-powered suggestions on the lead page (lead score with reasons and next step, company brief with talking points and open questions, a summary of notes and calls that can be added to the notes, an e-mail draft that opens in the composer), a call script generator on the scripts page (the draft becomes a versioned script, its objections go to the objection list) and live objection help on the calling screen. Answers are structured and grounded in the CRM data only; the model is told not to invent facts and to treat CRM text as data, not instructions. Phone numbers and e-mail addresses are never sent. Nothing is saved or sent without a click. A daily request quota per workspace, a usage log without content, refusal fallbacks enabled. Hungarian or English answers, following the UI. Without an API key it is not offered. |
| **Billing** | Free ($0: 200 active leads, 1 user), Pro ($19/month: unlimited leads, automations, e-mail, lead discovery, cloud calling, AI assistant) and Team ($79/month: as Pro, 5 users). Owners upgrade through Stripe Checkout with a one-time free trial and manage payment methods, invoices, plan changes and cancellation in the Stripe Customer Portal. Signed, idempotent webhooks keep the subscription in sync; a failed payment keeps the plan while Stripe retries and notifies the owners, and a cancelled subscription falls back to Free (data is kept, new leads beyond the limit are refused). Operators can exempt a workspace. Without Stripe keys nothing is limited. |
| **Platform administration** | Operator console (`/admin`) for the accounts listed in `CALLFORGE_PLATFORM_OPERATORS`, with mandatory 2FA: platform usage and daily calls, system health (database, event delivery, automation queue, sessions, lockouts), workspaces with usage figures and suspension, accounts with disabling (ends all sessions), feature flags platform-wide and per workspace, support tickets and abuse reports (users file them from any page and see the reply), and an operator log. Operators see aggregates, not leads or calls; every operator action also lands in the affected workspace's audit log. |
| **Dashboard** | Calls, contacts and positive outcomes for today, this week and this month compared with the previous period. 30-day chart, progress towards the daily goal, and a team leaderboard. |

## Quick start (Docker)

```bash
cp .env.example .env
```

```bash
docker compose up --build
```

Open http://localhost:8000 and sign up. The first user becomes the owner of their workspace.

## Development

The backend needs JDK 25 and a PostgreSQL 17 database. The easiest way to get the database is
`docker compose up postgres`.

```bash
cd backend && mvn spring-boot:run
```

```bash
cd frontend && npm install && npm run dev
```

The frontend runs on http://localhost:3000 and proxies `/api` to `BACKEND_URL` (default `http://localhost:8080`).

* API documentation (Swagger UI): http://localhost:8080/api/docs
* Regenerate the TypeScript API types after changing the backend API: `cd frontend && npm run api:types`

### Tests

Backend unit and integration tests use Testcontainers, so Docker is required. To run them
against an existing database instead, set `CALLFORGE_TEST_DB_URL`, `CALLFORGE_TEST_DB_USER` and `CALLFORGE_TEST_DB_PASSWORD`.

```bash
cd backend && mvn verify
```

Frontend lint, types and unit tests (Vitest):

```bash
cd frontend && npm run lint && npm run typecheck && npm test
```

End-to-end and accessibility tests (Playwright + axe) need the backend running on :8080, started with
`CALLFORGE_PLATFORM_OPERATORS=operator@callforge.test CALLFORGE_PLATFORM_REQUIRE_2FA=false CALLFORGE_EMAIL_DEV_OUTBOX=true CALLFORGE_DISCOVERY_DEMO=true CALLFORGE_AI_DEV=true`
(operator console, a fake development mailbox, an invented business directory and canned AI answers):

```bash
cd frontend && npx playwright install chromium && npm run e2e
```

## Production

1. Point a domain at the server.
2. In `.env`, set `CALLFORGE_DOMAIN`, a strong `POSTGRES_PASSWORD`, `CALLFORGE_PUBLIC_URL=https://<domain>`
   and `CALLFORGE_ENCRYPTION_KEY` (for example `openssl rand -base64 32`; keep it stable).
3. Optional integrations are switched on by their keys in `.env` (see `.env.example`): Google/Microsoft OAuth for
   e-mail, Google Places for lead discovery, Stripe for billing, Twilio for cloud calling and
   `CALLFORGE_ANTHROPIC_API_KEY` for the AI assistant.
4. Start the stack:

   ```bash
   docker compose -f compose.yaml -f compose.production.yaml up -d
   ```

Caddy obtains TLS certificates automatically, and secure cookies are enabled. Prometheus scrapes
`/actuator/prometheus` on the private network and is published on `127.0.0.1:9090` only.
Back up the `postgres-data` volume, for example with a nightly `pg_dump`.

## Project layout

```
backend/          Spring Boot 4 · Spring Modulith · JPA + jOOQ · Flyway
  src/main/java/com/callforge/{identity,workspace,lead,campaign,calling,followup,pipeline,script,proposal,notification,automation,email,discovery,billing,telephony,ai,platform,compliance,analytics,shared}
frontend/         Next.js 16 · React 19 · Tailwind 4 · TanStack Query/Table · next-intl
  src/app/[locale]/…   routes        src/features/…   feature UI        src/messages/   hu / en
  e2e/            Playwright + axe
infrastructure/   Caddy and Prometheus configuration
docs/             architecture, KPI definitions, ADRs
compose.yaml      local stack; compose.production.yaml for production overrides
```

See [docs/architecture/overview.md](docs/architecture/overview.md) for how the modules,
tenancy and calling engine work, and [docs/architecture/analytics.md](docs/architecture/analytics.md)
for KPI definitions.

## Roadmap

The specification defines more modules than this first iteration covers. Not built yet:

* Emailing proposals directly from the proposal page.
* Enrichment of leads from further data sources.
* Call recording and transcription for cloud calls (needs a consent flow).
* AI transcription and summaries of recorded calls (depends on call recording).
* Webhooks, and e-mail/push delivery of notifications.
