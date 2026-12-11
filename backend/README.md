# backend/

**Owner:** Kai (Backend and Auth)

> **Status:** Built by Letsbecool + Claude with Kai's go-ahead (2026-12-11); Kai to review the stack and contract.

Email auth, users, groups, clans, scoring and streak engine, leaderboards, chat service, game-completion detection, and the API contract that Android and web consume.

Requirements and client asks: [`docs/handouts/backend.md`](../docs/handouts/backend.md). The contract is [`api/openapi.yaml`](api/openapi.yaml) (OpenAPI 3.1); Android and web should generate typed clients from it.

## Stack

Node 24, TypeScript (strict, ESM), Fastify 5, Postgres via Drizzle ORM, Zod for input validation, Vitest.

- **Dev and tests:** embedded Postgres via PGlite (`@electric-sql/pglite`). No install, no Docker. Without `DATABASE_URL` the data lives in `./.data/pglite` (git-ignored); tests use a fresh in-memory instance per test file.
- **Production:** set `DATABASE_URL` and the same code runs on node-postgres.

## Run it

```bash
cd backend
npm install
npm run dev          # http://localhost:3000, migrates the dev DB on boot
```

Login codes are printed in the server log (`[dev email] login code for you@x.com: 123456`); there is no real email provider yet. Quick try:

```bash
curl -X POST localhost:3000/auth/start  -H 'content-type: application/json' -d '{"email":"you@example.com"}'
# read the code from the log, then:
curl -X POST localhost:3000/auth/verify -H 'content-type: application/json' -d '{"email":"you@example.com","code":"123456"}'
curl localhost:3000/me -H 'authorization: Bearer <token>'
```

| Script | What it does |
|---|---|
| `npm run dev` | Server with reload (`tsx watch`), loads `.env` if present |
| `npm run build` / `npm start` | Compile to `dist/` / run the compiled server |
| `npm test` | Vitest (API tests with `app.inject` + PGlite, plus OpenAPI checks) |
| `npm run typecheck` | `tsc --noEmit` over `src` and `test` |
| `npm run db:generate` | Diff `src/db/schema.ts` into a new SQL migration in `drizzle/` |
| `npm run db:migrate` | Apply migrations to `DATABASE_URL` (or the local PGlite dir) |

Config is environment-only; see [`.env.example`](.env.example). `AUTH_SECRET` and `DATABASE_URL` are required when `NODE_ENV=production`. Migrations also run on server boot.

## Layout

```
api/openapi.yaml        the contract (every endpoint; x-status says implemented | spec-only)
drizzle/                generated SQL migrations (commit them)
src/
  app.ts                buildApp(): wires plugins + modules; tests call this with app.inject
  server.ts             loads env, opens the DB, migrates, listens
  context.ts            AppContext (db, env, email sender, clock) passed to every service
  config/env.ts         validated environment
  config/games.ts       game catalog: ids, URLs, completion signal, reset rule, weight
  db/schema.ts          all tables; client.ts picks PGlite vs node-postgres; migrate.ts
  email/sender.ts       EmailSender interface + console (dev) and in-memory (tests) senders
  lib/                  errors (AppError + uniform error shape), crypto helpers
  plugins/auth.ts       Bearer-token preHandler
  modules/<area>/       routes.ts (HTTP + Zod parsing) and service.ts (logic + queries)
test/                   Vitest suites; helpers.ts builds an app on a fresh in-memory DB
```

To add an area (results, leaderboards, chat, devices): create `src/modules/<area>/{routes,service}.ts`, register it in `src/app.ts`, then flip the operation's `x-status` to `implemented` in the spec. `test/openapi.test.ts` fails if the spec and the registered routes disagree.

## Endpoints

Implemented now: `GET /health`, `POST /auth/start`, `POST /auth/verify`, `POST /auth/logout`, `GET /me`, `PATCH /me`, `GET /games`, `POST /groups`, `POST /groups/join`, `GET /groups`, `GET /groups/{id}`, `PATCH /groups/{id}`.

Spec-only (schema and migrations exist, no handlers yet): `GET /groups/{id}/today`, `GET /groups/{id}/leaderboard`, `POST /results`, `GET /results/today`, `GET /leaderboards/players`, `GET /leaderboards/clans`, `GET`/`POST /chat/{gameId}/{scope}`, `GET /chat/ws` (WebSocket), `POST /devices`, `GET /join/{code}`.

## Decisions to review

- **Auth:** 6-digit OTP, HMAC-hashed, 10 minute expiry, single use, burned after 5 wrong guesses, max 5 codes per email per 15 minutes (counted in the DB so it works across instances). Sessions are opaque 256-bit tokens, stored as SHA-256, valid 90 days. `POST /auth/start` always returns 204 so it cannot enumerate accounts.
- **Day boundaries:** the user's IANA `timezone` (set via `PATCH /me`) drives `LOCAL_MIDNIGHT` games; `UTC_AT` games use a fixed UTC time. Not used until results land.
- **Scoring weights** live in `src/config/games.ts` and are never serialized (`toPublicGame`).
- **Games table:** the catalog stays in code (source of truth); the `games` table mirrors ids so foreign keys work, and is upserted on boot.
- **Realtime chat:** WebSocket at `/chat/ws`, first-frame auth (browsers cannot set headers), REST is the only write path. Documented in the spec.
- **Not in the handout, added:** `POST /auth/logout`, `GET /groups/{id}`, `PATCH /me` (`displayName`, `timezone`), `GET /join/{code}` preview page (handout section 3), and `platform` on `POST /devices`.
- **Not decided:** leaving or removing members from a group, group size caps, group bonus definition, streak rules, what an unparseable result does to chat unlock.
