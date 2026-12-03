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
* Tenant isolation: every query is filtered by workspace, and resources of other workspaces respond with 404.
* Role-based permissions per workspace (owner, admin, manager, sales rep, viewer).
* Input validation (Bean Validation), and errors as RFC 9457 problem details without stack traces.
* A suppression list ("do not call") enforced by the calling engine.
* Actuator endpoints are not routed publicly by Caddy.
* Public proposal links (`/p/<token>`) are capability URLs: a 256-bit random token, the only route under
  `/api/v1/public/**` that needs no session. They expose one proposal's sent snapshot, never the draft, and
  accept/decline still requires a CSRF token and names the exact version. Unknown tokens answer 404. The pages
  are marked `noindex`.

## Planned
TOTP two-factor authentication, PostgreSQL row-level security as a second isolation layer,
an audit log, login rate limiting and account lockout, and signed outgoing webhooks.
