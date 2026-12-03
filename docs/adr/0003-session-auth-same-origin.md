# ADR 0003 – Server-side sessions on a single origin

**Status:** accepted

## Context
The app is used all day in a browser. JWTs in local storage are exposed to XSS and are hard
to revoke. Cross-origin APIs need CORS and `SameSite=None` cookies.

## Decision
* Spring Session JDBC stores sessions in PostgreSQL. The `CALLFORGE_SESSION` cookie is
  `HttpOnly`, `SameSite=Lax`, and `Secure` in production.
* Passwords are hashed with Argon2id.
* CSRF uses Spring Security's SPA mode: an `XSRF-TOKEN` cookie that the client echoes back in `X-XSRF-TOKEN`.
* Caddy serves the frontend and `/api` from one domain. In development, Next.js proxies `/api`.

## Consequences
* Sessions can be revoked server-side, and there is no token handling in JavaScript.
* Any number of backend instances can share sessions through the database.
* Mobile apps (future) will need a token flow in addition to this one.
