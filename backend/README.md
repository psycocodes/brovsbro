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

Config is environment-only; see [`.env.example`](.env.example). `AUTH_SECRET` and `DATABASE_URL` are required when `NODE_ENV=production`. `WEB_APP_URL` (default `http://localhost:5173`) is the web app origin used by invite pages. Migrations also run on server boot.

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

Implemented now: `GET /health`, `POST /auth/start`, `POST /auth/verify`, `POST /auth/logout`, `GET /me`, `PATCH /me`, `GET /games`, `POST /groups`, `POST /groups/join`, `GET /groups`, `GET /groups/{id}`, `PATCH /groups/{id}`, `GET`/`POST /chat/{gameId}/{scope}`, `GET /chat/ws` (WebSocket), `POST /devices`, `GET /join/{code}`.

Spec-only (schema and migrations exist, no handlers yet): `GET /groups/{id}/today`, `GET /groups/{id}/leaderboard`, `POST /results`, `GET /results/today`, `GET /leaderboards/players`, `GET /leaderboards/clans`.

## Chat

**Unlock rule.** Post-game chat for a game opens once the caller has an accepted result (`results.parse_status` of `PARSED` or `MANUAL`; `UNPARSEABLE` does not unlock) for that game on the current game-day. Otherwise REST answers `403 CHAT_LOCKED` and a WebSocket `subscribe` answers an `error` frame with the same code. The check is `hasCompletedToday(ctx, userId, gameId)` in `src/modules/chat/unlock.ts`. **Temporary:** "today" is the current UTC day (`chatDayStart`), and history is cut at the same boundary so rooms roll over daily. The results module must replace this with the real game-day helper (reset rule + user timezone); that one file is the only place to change.

**Rooms.** `(gameId, scope, groupId)` per day. `group` rooms need membership (`403 FORBIDDEN` otherwise, same answer for non-existent groups) and the game must be in the group's games (404). `global` rooms are open to everyone who finished that game today. Messages are trimmed, 1 to 500 characters, and each user may post 5 per 10 seconds (`429 RATE_LIMITED` with `Retry-After`; counted in `chat_messages`, so it holds across instances). History pages newest-first; `nextBefore` is the id of the oldest message returned and is passed back as `before`.

**Realtime protocol** (`GET /chat/ws`, full frame schemas in the spec). JSON text frames, one object each, discriminated by `type`.

1. Connect, then send `{type:"auth", token}` within 5 s (or send `Authorization: Bearer` on the upgrade request). Server replies `{type:"ready", userId}`; on failure `error` `UNAUTHORIZED` and close `4401`.
2. `{type:"subscribe", ref?, gameId, scope, groupId?}` gets `subscribed` (echoing `ref`) or an `error` (`CHAT_LOCKED`, `FORBIDDEN`, `NOT_FOUND`, `VALIDATION_ERROR`). `unsubscribe` gets `unsubscribed`. Up to 64 subscriptions per socket.
3. Anyone's REST `POST` fans out as `{type:"message", message}` to every socket subscribed to that room (including the sender's). Sockets never send chat text.
4. `{type:"ping"}` gets `{type:"pong"}`; send one at least every 30 s. Sockets silent for 60 s are closed with `4408`. Frames over 16 KiB close the socket.
5. `{type:"chat_unlocked", gameId}` is pushed to all of a user's sockets when the results module calls `app.chat.notifyChatUnlocked(userId, gameId)`.

Fan-out goes through the `PubSub` interface (`src/modules/chat/pubsub.ts`). The default `InProcessPubSub` only reaches sockets on the same instance; to run several instances, implement `PubSub` on Postgres LISTEN/NOTIFY or Redis and pass it as `buildApp({ chat: { pubsub } })`.

**Try it locally** (after `npm run dev`, logging in as in "Run it" to get `$TOKEN`). There are no results yet, so seed one to unlock a game; with the embedded DB, stop the server and use any Postgres client, or temporarily `insert` through a script. For a quick look at the protocol with `ws` (already a dev dependency):

```bash
node -e "
const {WebSocket}=require('ws'); const ws=new WebSocket('ws://localhost:3000/chat/ws');
ws.on('open',()=>{ws.send(JSON.stringify({type:'auth',token:process.env.TOKEN}));
  ws.send(JSON.stringify({type:'subscribe',ref:'1',gameId:'wordle',scope:'global'}));});
ws.on('message',m=>console.log(m.toString()));"
# in another shell, once wordle is unlocked for that user:
curl -X POST localhost:3000/chat/wordle/global -H "authorization: Bearer $TOKEN" -H 'content-type: application/json' -d '{"text":"gg"}'
```

Without a result the subscribe frame answers `CHAT_LOCKED`, which is also a fine thing to see. `test/chat.test.ts` and `test/chat-ws.test.ts` show how to seed `results` rows directly (`test/chat-helpers.ts`).

## Devices and invite pages

`POST /devices` upserts `{fcmToken, platform}` by token (a token moves to whoever registers it last). Nothing is sent yet: `PushSender` (`src/modules/devices/push.ts`) is an interface with a logging no-op, to be replaced by an FCM implementation once a Firebase project exists.

`GET /join/{code}` serves a small HTML page (no auth) with `og:title` / `og:description` carrying only the group name and member count, a "Open in the app" link to `brovsbro://join/CODE`, and a "Continue in the browser" link to `${WEB_APP_URL}/join/CODE`. Unknown codes get a 404 page. All dynamic text is HTML-escaped and the page ships a strict CSP.

## Decisions to review

- **Auth:** 6-digit OTP, HMAC-hashed, 10 minute expiry, single use, burned after 5 wrong guesses, max 5 codes per email per 15 minutes (counted in the DB so it works across instances). Sessions are opaque 256-bit tokens, stored as SHA-256, valid 90 days. `POST /auth/start` always returns 204 so it cannot enumerate accounts.
- **Day boundaries:** the user's IANA `timezone` (set via `PATCH /me`) drives `LOCAL_MIDNIGHT` games; `UTC_AT` games use a fixed UTC time. Not used until results land.
- **Scoring weights** live in `src/config/games.ts` and are never serialized (`toPublicGame`).
- **Games table:** the catalog stays in code (source of truth); the `games` table mirrors ids so foreign keys work, and is upserted on boot.
- **Realtime chat:** WebSocket at `/chat/ws`, first-frame auth (browsers cannot set headers), REST is the only write path. See "Chat" above and the spec. Chat is gated on `hasCompletedToday` (temporary UTC-day logic until the results module lands).
- **Not in the handout, added:** `POST /auth/logout`, `GET /groups/{id}`, `PATCH /me` (`displayName`, `timezone`), `GET /join/{code}` preview page (handout section 3), and `platform` on `POST /devices`.
- **Not decided:** leaving or removing members from a group, group size caps, group bonus definition, streak rules, what an unparseable result does to chat unlock.
