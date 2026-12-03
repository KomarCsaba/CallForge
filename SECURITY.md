# Security

## Reporting a vulnerability
Please do not open a public issue. Report vulnerabilities privately through GitHub's
"Report a vulnerability" (Security → Advisories) on this repository. We aim to respond within
3 business days.

## What is in place
* Argon2id password hashing (Spring Security defaults).
* Server-side sessions (Spring Session JDBC) with an `HttpOnly`, `SameSite=Lax` cookie, `Secure` in production.
* CSRF protection for every state-changing request (double-submit cookie, SPA mode).
* Content-Security-Policy, HSTS (Caddy), `X-Content-Type-Options`, a strict referrer policy.
* Tenant isolation, twice: every query is filtered by workspace (resources of other workspaces respond
  with 404), and PostgreSQL row-level security confines the database connection of a workspace request
  to that workspace, so a query that forgets its filter still cannot read or write another tenant's
  rows. See [ADR 0004](docs/adr/0004-row-level-security.md).
* Optional TOTP two-factor authentication (RFC 6238) with ten single-use recovery codes (stored as
  SHA-256 hashes). TOTP secrets are encrypted with AES-256-GCM (`CALLFORGE_ENCRYPTION_KEY`), codes
  cannot be replayed, and the second step allows five attempts within five minutes.
* Account lockout: five failed sign-ins within 15 minutes lock the e-mail address for 15 minutes, whether or
  not an account exists (no enumeration). Per-IP rate limits on sign-in, sign-up and public links (HTTP 429).
* Changing the password or enabling 2FA signs out every other session of the account.
* An append-only audit log of sign-ins, failed attempts, 2FA changes, member and role changes, workspace
  changes and data exports, with IP address and user agent. Owners and admins see it in Settings;
  every user sees their own account activity.
* Full workspace data export (CSV in a ZIP) for owners and admins, with spreadsheet formula injection defused.
* Role-based permissions per workspace (owner, admin, manager, sales rep, viewer).
* Input validation (Bean Validation), and errors as RFC 9457 problem details without stack traces.
* A suppression list ("do not call") enforced by the calling engine.
* Actuator endpoints are not routed publicly by Caddy.
* Public proposal links (`/p/<token>`) are capability URLs: a 256-bit random token, the only route under
  `/api/v1/public/**` that needs no session. They expose one proposal's sent snapshot, never the draft, and
  accept/decline still requires a CSRF token and names the exact version. Unknown tokens answer 404. The pages
  are marked `noindex`.

* Platform operators are named in configuration (`CALLFORGE_PLATFORM_OPERATORS`), never in the database, so
  no request can grant operator rights. The operator API answers 404 to everyone else and refuses operators
  without two-factor authentication. Operators see aggregate figures and account data, not leads, calls or
  proposals; each operator action (including opening a workspace's details) is written to the audit log of the
  affected workspace, where its owners can see it.
* Suspending a workspace closes it to its members at once (every workspace request is checked); disabling an
  account deletes all of its sessions and refuses further sign-ins, after the password check so that the
  response does not reveal whether an account exists.

* Mailbox OAuth tokens are encrypted at rest with the same AES-256-GCM key as TOTP secrets. The OAuth `state`
  is a random value bound to the user's session and expires after ten minutes. Outgoing headers are stripped of
  line breaks (no header injection). A message is claimed before it is handed to the provider, so it is never
  sent twice, even with several backend instances.

* The website check is the only feature that fetches user-supplied addresses. It allows only http and https on
  ports 80 and 443, refuses user info in URLs, and resolves every redirect hop before connecting, refusing
  loopback, private, link-local, carrier-grade NAT, multicast, unique-local and IPv4-mapped private addresses
  (so cloud metadata endpoints cannot be reached). Responses are capped at 2 MB and 10 seconds.
* Business directory searches are limited per workspace and day and logged with source and criteria.

* Stripe webhooks are accepted only with a valid `Stripe-Signature` (HMAC-SHA256 over the raw body, compared in
  constant time, at most five minutes old); each event is applied once. The endpoint is exempt from CSRF and
  answers 404 while billing is not configured. Card data never reaches CallForge: payment happens on Stripe's
  pages. Only the workspace owner can start a checkout or open the billing portal.

* Twilio webhooks are accepted only with a valid `X-Twilio-Signature`, computed over the configured public URL.
  The browser cannot choose the destination of a cloud call: it names a CallForge call, and the server dials
  that call's number once, for its owner only, and never a suppressed number. Voice tokens expire after an
  hour and cannot receive calls.

* The AI assistant sends Anthropic only the CRM fields a task needs, never phone numbers or e-mail addresses, and
  stores no prompts or answers (only task, lead, user and token counts). CRM text is fenced off as data in the
  prompt so instructions hidden in notes are not followed, and every suggestion needs a person to apply it. Viewers
  cannot use it; requests are limited per workspace and day. Under Anthropic's commercial terms API inputs and
  outputs are not used for model training; see Anthropic's data retention policy for how long they are kept.

## Planned
Signed outgoing webhooks, WebAuthn/passkeys, and enforcing 2FA per workspace.
