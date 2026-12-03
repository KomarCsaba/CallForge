# Contributing

## Prerequisites
* JDK 25, Maven 3.9+
* Node.js 24
* Docker (Testcontainers starts PostgreSQL for backend tests; Compose runs the full stack)

## Workflow
1. Branch from `main`.
2. Keep module boundaries: other modules may only use a module's base package. `ModularityTest` fails otherwise.
3. Every schema change is a new Flyway migration (`backend/src/main/resources/db/migration/V<n>__*.sql`). Never edit an applied migration.
4. If you change an API, regenerate the client types with the backend running:
   `cd frontend && npm run api:types`.
5. Every user-facing string goes into **both** `frontend/src/messages/hu.json` and `en.json`. A unit test checks that the keys match.
6. Before pushing:
   ```bash
   (cd backend && mvn -B verify)
   (cd frontend && npm run lint && npm run typecheck && npm test && npm run build)
   ```

## Conventions
* Backend: records for DTOs, with JSpecify `@Nullable` on optional fields (this drives the OpenAPI "required" lists). Services take `WorkspaceAccess` first, and domain errors are subclasses of the `shared` exceptions.
* Frontend: feature code lives in `src/features/<feature>`, reusable primitives in `src/components/ui`. Server state goes through TanStack Query, local persistent state through small Zustand stores.
* Commits: imperative subject line, and explain the *why* in the body.
