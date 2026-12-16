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

Google sign-in is the same session by another route: set `GOOGLE_CLIENT_IDS` and `POST /auth/google` with `{"idToken": "..."}` returns the same `{ token, user }` as `/auth/verify` (see "Google sign-in" below).

| Script | What it does |
|---|---|
| `npm run dev` | Server with reload (`tsx watch`), loads `.env` if present |
| `npm run build` / `npm start` | Compile to `dist/` / run the compiled server |
| `npm test` | Vitest (API tests with `app.inject` + PGlite, plus OpenAPI checks) |
| `npm run typecheck` | `tsc --noEmit` over `src` and `test` |
| `npm run db:generate` | Diff `src/db/schema.ts` into a new SQL migration in `drizzle/` |
| `npm run db:migrate` | Apply migrations to `DATABASE_URL` (or the local PGlite dir) |

Config is environment-only; see [`.env.example`](.env.example). `AUTH_SECRET` and `DATABASE_URL` are required when `NODE_ENV=production`. `WEB_APP_URL` (default `http://localhost:5173`) is the web app origin used by invite pages. `GOOGLE_CLIENT_IDS` (optional, comma-separated OAuth client ids) turns on Google sign-in; unset, `POST /auth/google` answers `503 GOOGLE_NOT_CONFIGURED` and everything else works. Migrations also run on server boot.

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
  config/scoring.ts     normalisation curves, puzzle epochs, streak/group-bonus/clan rules, policy flags
  db/schema.ts          all tables; client.ts picks PGlite vs node-postgres; migrate.ts
  email/sender.ts       EmailSender interface + console (dev) and in-memory (tests) senders
  modules/auth/google.ts GoogleVerifier interface + jose implementation (tests inject a fake)
  lib/                  errors (AppError + uniform error shape), crypto helpers
  plugins/auth.ts       Bearer-token preHandler
  modules/<area>/       routes.ts (HTTP + Zod parsing) and service.ts (logic + queries)
test/                   Vitest suites; helpers.ts builds an app on a fresh in-memory DB
```

To add an area (results, leaderboards, chat, devices): create `src/modules/<area>/{routes,service}.ts`, register it in `src/app.ts`, then flip the operation's `x-status` to `implemented` in the spec. `test/openapi.test.ts` fails if the spec and the registered routes disagree.

## Endpoints

Implemented now: `GET /health`, `POST /auth/start`, `POST /auth/verify`, `POST /auth/google`, `POST /auth/logout`, `GET /me`, `PATCH /me`, `GET /games`, `POST /groups`, `POST /groups/join`, `GET /groups`, `GET /groups/{id}`, `PATCH /groups/{id}`, `POST /groups/{id}/leave`, `GET /groups/{id}/today`, `GET /groups/{id}/leaderboard`, `POST /results`, `GET /results/today`, `GET /leaderboards/players`, `GET /leaderboards/clans`, `GET`/`POST /chat/{gameId}/{scope}`, `GET /chat/ws` (WebSocket), `POST /devices`, `GET /join/{code}`. Nothing is spec-only any more.

## Google sign-in

`POST /auth/google` with `{ "idToken": "<Google ID token>" }` returns 200 with `{ token, user }`, identical to `POST /auth/verify` (both go through `openSession` in `modules/auth/service.ts`).

- **Verification** (`modules/auth/google.ts`, library: `jose`): RS256 signature against Google's published keys (`https://www.googleapis.com/oauth2/v3/certs`, fetched lazily and cached by jose), issuer `accounts.google.com` or `https://accounts.google.com`, expiry, audience in `GOOGLE_CLIENT_IDS`, and `email_verified === true`. Other algorithms (including `none`) are refused.
- **Errors.** Any bad token is `401 INVALID_GOOGLE_TOKEN` with a fixed message, never saying which check failed. The token is never logged. No `GOOGLE_CLIENT_IDS` is `503 GOOGLE_NOT_CONFIGURED` (checked before the body), and the server still starts. A failure to reach Google's key endpoint is not a bad token; it surfaces as a 500 and is logged.
- **Identity.** The lowercased email is the single identity, so the same address via code and via Google is the same user and Google adds no new tables (no schema change). First login creates the user with the token's `given_name` (else `name`) as display name if it is 1 to 40 characters after trimming, otherwise the usual default (local part of the email). An existing user is never renamed.
- **Testing.** The verifier is an interface on `AppContext.googleVerifier` (like `EmailSender`); tests inject `FakeGoogleVerifier` (`test/helpers.ts`) and exercise the real `JoseGoogleVerifier` with a locally generated key (`test/google-auth.test.ts`), so nothing touches the network. Real Google tokens are unverified end to end; see "Decisions to review".

## Chat

**Unlock rule.** Post-game chat for a game opens once the caller has an accepted result for that game on the current game-day (the game's reset rule in the user's timezone; see "Results, scoring, streaks and the group bonus"). Unparseable text and `MANUAL` results count while `UNPARSEABLE_COUNTS_AS_DONE` is on (the default), so `POST /results` `chatUnlocked` and chat agree. Otherwise REST answers `403 CHAT_LOCKED` and a WebSocket `subscribe` answers an `error` frame with the same code. The check is `hasCompletedToday(ctx, userId, gameId)` in `src/modules/chat/unlock.ts`, a thin wrapper over the results module's game-day logic; history is cut at the start of the caller's current game-day (`chatDayStart`) so rooms roll over with the game.

**Rooms.** `(gameId, scope, groupId)` per day. `group` rooms need membership (`403 FORBIDDEN` otherwise, same answer for non-existent groups) and the game must be in the group's games (404). `global` rooms are open to everyone who finished that game today. Messages are trimmed, 1 to 500 characters, and each user may post 5 per 10 seconds (`429 RATE_LIMITED` with `Retry-After`; counted in `chat_messages`, so it holds across instances). History pages newest-first; `nextBefore` is the id of the oldest message returned and is passed back as `before`.

**Realtime protocol** (`GET /chat/ws`, full frame schemas in the spec). JSON text frames, one object each, discriminated by `type`.

1. Connect, then send `{type:"auth", token}` within 5 s (or send `Authorization: Bearer` on the upgrade request). Server replies `{type:"ready", userId}`; on failure `error` `UNAUTHORIZED` and close `4401`.
2. `{type:"subscribe", ref?, gameId, scope, groupId?}` gets `subscribed` (echoing `ref`) or an `error` (`CHAT_LOCKED`, `FORBIDDEN`, `NOT_FOUND`, `VALIDATION_ERROR`). `unsubscribe` gets `unsubscribed`. Up to 64 subscriptions per socket.
3. Anyone's REST `POST` fans out as `{type:"message", message}` to every socket subscribed to that room (including the sender's). Sockets never send chat text.
4. `{type:"ping"}` gets `{type:"pong"}`; send one at least every 30 s. Sockets silent for 60 s are closed with `4408`. Frames over 16 KiB close the socket.
5. `{type:"chat_unlocked", gameId}` is pushed to all of a user's sockets when the results module calls `app.chat.notifyChatUnlocked(userId, gameId)`.

Fan-out goes through the `PubSub` interface (`src/modules/chat/pubsub.ts`). The default `InProcessPubSub` only reaches sockets on the same instance; to run several instances, implement `PubSub` on Postgres LISTEN/NOTIFY or Redis and pass it as `buildApp({ chat: { pubsub } })`.

**Try it locally** (after `npm run dev`, logging in as in "Run it" to get `$TOKEN`). Unlock a game first by submitting a result (`POST /results` with `{"gameId":"krillion","text":"done","source":"MANUAL","capturedAt":0}` works for any game). For a quick look at the protocol with `ws` (already a dev dependency):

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
- **Google sign-in** was requested by the project lead on 2026-12-16 (not in the original handout). Kai, please review: it adds one dependency (`jose`), one endpoint (`POST /auth/google`), two error codes (`INVALID_GOOGLE_TOKEN`, `GOOGLE_NOT_CONFIGURED`) and the `GOOGLE_CLIENT_IDS` env var. Open choices: no rate limit on the endpoint yet (Google's signature check is the gate); we trust Google's `email_verified` and do not link by Google `sub`, so an email change on the Google side creates a new user; there is no account-linking prompt between code and Google logins because the email is the identity.
- **Day boundaries:** see "Results, scoring, streaks and the group bonus" below.
- **Scoring weights** live in `src/config/games.ts` and are never serialized (`toPublicGame`). Everything else (curves, streak/bonus/clan rules, policy flags) is in `src/config/scoring.ts`.
- **Games table:** the catalog stays in code (source of truth); the `games` table mirrors ids so foreign keys work, and is upserted on boot.
- **Realtime chat:** WebSocket at `/chat/ws`, first-frame auth (browsers cannot set headers), REST is the only write path. See "Chat" above and the spec. Chat is gated on `hasCompletedToday` (temporary UTC-day logic until the results module lands).
- **Not in the handout, added:** `POST /auth/logout`, `GET /groups/{id}`, `PATCH /me` (`displayName`, `timezone`), `GET /join/{code}` preview page (handout section 3), and `platform` on `POST /devices`.
- **Leaving a group:** `POST /groups/{id}/leave` (204; non-members 404). The creator leaving passes `created_by` to the earliest-joined remaining member (ties on user id); the last member leaving deletes the group and cascades its games, memberships and group chat. Results are kept and boards read current membership. The group row is locked `FOR UPDATE` in the transaction so concurrent leaves cannot orphan a group. Rejoining is just `POST /groups/join` again.
- **`GroupMember.doneToday`:** number of the group's games the member has an accepted result for on their own current game-day (`completedGamesToday` in `modules/results/service.ts`: each game's reset rule in the member's profile timezone, `UNPARSEABLE_COUNTS_AS_DONE` honoured, same predicate as chat unlock). Returned wherever `Group.members` is (create, join, get, patch).
- **Not decided:** removing other members from a group (kick), group size caps. (Group bonus, streak rules and unparseable-result policy now have defaults, see below and the open questions.)

## Results, scoring, streaks and the group bonus

All tunables are in [`src/config/scoring.ts`](src/config/scoring.ts) (curves, epochs, flags, bonus, clans) and `weight` in [`src/config/games.ts`](src/config/games.ts). Nothing here is returned to clients.

**Submitting (`POST /results`).** Clients send the raw share text. The server picks the game's parser from `src/modules/results/parsers/` (one file per game, registry in `index.ts`), which returns the puzzle key, raw score fields and a `normalizedScore` 0..100. `points = round(normalizedScore * game.weight)`. The endpoint answers 200 with `{ accepted, duplicate, puzzleId, score, chatUnlocked, reason }`; only an unknown game or a malformed body is a 400. `source` is one of `WEB_SHARE | CLIPBOARD | MANUAL | PASTE | SHARE_INTENT`.

| Game | Parser | Format status |
|---|---|---|
| Wordle | `Wordle 1,234 3/6*` (`X/6`, hard-mode `*`) | Verified format. Epoch #0 = 2021-06-19 verified (#1000 = 2024-03-15). |
| Connections | `Puzzle #N` + coloured-square rows; mixed row = mistake, 4 mistakes = loss | Format from public reproductions. Epoch #1 = 2023-06-12 verified against dated puzzles (#912 = 2025-12-09, #1048 = 2026-04-24). |
| Worldle | `#Worldle #N (date) 3/6 (pct%)` | Header from public share output; body (arrows) unverified. Epoch #0 = 2022-01-21 cross-checked only on one third-party page (#1775 = 2026-12-01). |
| Globle | globe-emoji header with `Mon D, YYYY`, coloured squares or "N tries" | **Unverified**: reconstructed and kept tolerant. No puzzle number; validated by the header date. |
| NYT Mini | sentence with a clock time (`0:42`, `1:02:03`), optional date (`M/D/YYYY`) | **Unverified** wording; a bare time is accepted when sent for this game. |
| NYT Crossword | same, needs the word "Crossword" | **Unverified**, same as the Mini. |
| Krillion | `Krillion #154 🦐`, score on the next line, one emoji per prompt | Parsed from **two real shares** (2026-12-16, identical via the app's Share and Copy; both puzzle #154): the score line and the 7-emoji row match. The header 🦐 is branding (same at 100 and 355 points) and is ignored; ⬛ is a missed prompt (counted); the other prompt emoji meanings are unknown (stored, not scored). Scoring uses the game's results-screen tiers (read 2026-12-16: 0-150 Plankton, 151-250 Schooler, 251-350 Rare, 351-449 Deep cut, 450+ "One in a krillion"): `min(score / 450, 1) * 100` (`SCORING.krillion.topTierScore`), so 355 is about 79 and 450+ is full marks. 700 (7 prompts at most 100 each, third-party guides) is only a plausibility limit: a higher score is unparseable. Epoch #1 = 2026-07-16 rests on one puzzle number (#154 = 2026-12-16). |
| Noillirk, Minellion, Cut the Shape, Poople, Minute Cryptic, neal.fun | generic fallback | Any non-blank text; flat participation score (50). One result per game per game-day. |

Text that is clearly another game's share (for example Wordle text sent as Connections, or a Krillion share sent for any other game) is rejected with `WRONG_GAME`. Krillion text that does not parse (no score line, score over 700) follows the `UNPARSEABLE` policy below; it gets no generic participation credit.

**Game-day and "today's puzzle".** Each result belongs to a *game-day* (`results.game_day`, a calendar date label). `LOCAL_MIDNIGHT` games use the request's optional `timezone` (a valid one that differs from the profile is saved to the profile, an invalid one is ignored), else the profile timezone (`PATCH /me`), else UTC. `UTC_AT HH:MM` games use the UTC date of `now - HH:MM`. Numbered puzzles are mapped to a date (`PUZZLE_EPOCHS`), dated ones use the printed date; a puzzle within +-1 day of the player's game-day is accepted (timezone skew, `PUZZLE_DAY_TOLERANCE`), anything else is `WRONG_PUZZLE`. An accepted result counts on the puzzle's own date. Games with no puzzle number or date count on the player's game-day. `chatUnlocked` is true when the result's game-day is the player's current one or later.

**Idempotency.** Unique on (user, game, puzzle key). A resubmit returns the original with `accepted: true, duplicate: true`. A placeholder (unparseable or `MANUAL`) never adds to an existing result for the same game-day, and a later parseable result for that game-day replaces the placeholder instead of adding a second one.

**Unparseable text and `MANUAL`** (`UNPARSEABLE_COUNTS_AS_DONE`, default `true`, friend-trust): stored raw with `parse_status` `UNPARSEABLE`/`MANUAL`, 0 points, still accepted, unlock chat, and count for streaks. `accepted: true` with `reason: UNPARSEABLE` for text, `score: null` for `MANUAL`. Flip the flag to reject them instead (`accepted: false`, nothing stored).

**Streaks.** Consecutive game-days with at least one accepted result (any game). Alive if the player played yesterday but not yet today; 0 after a fully missed day. "Today" is the user's own local date. Computed on read from `results` (`modules/scoring/streaks.ts`); `GET /me` and the boards return it as `streakDays`. No points are attached to streaks yet.

**Group bonus** (default rule, isolated in `modules/scoring/groupBonus.ts`, thresholds in config). For a group, game and game-day: if the group has at least 3 members and at least 75% of its current members have an accepted result, each member with a result earns +25% of that result's points. It exists only in group scope: the group leaderboard and the clan board, counting only the group's chosen games. The global player board and `GET /me` use base points. `GET /groups/{id}/today` reports `bonusActive` per game.

**Boards.**
- `GET /groups/{id}/leaderboard?period=day|week|all`: every member, base + bonus points in the group's games, ties share a rank.
- `GET /leaderboards/players?period=&limit=&offset=`: players with points in the period, base points, plus `me` (the caller's row anywhere in the ranking, null if unranked).
- `GET /leaderboards/clans?period=&limit=&offset=`: groups with `isClan`, ranked by the sum of members' group-scope points (`CLANS.aggregate`; set `AVERAGE_PER_MEMBER` to remove the size advantage). Clan `streakDays` = consecutive game-days on which at least half the members played. Entries carry `isMine`; `me` is the caller's best-ranked clan (real rank, even outside the page) or null.
- **Periods are UTC days on the result's submission time**, for every board: `day` = since 00:00 UTC today, `week` = the last 7 UTC days including today, `all` = everything.
- Boards aggregate in memory (v1 scale). Move to SQL aggregation and a materialised streak table if a board gets large.

## Open questions for Kai

1. **Unparseable text and `MANUAL` unlock chat and keep streaks** (`UNPARSEABLE_COUNTS_AS_DONE`). Friend-trust default; is that acceptable, or should unparseable text be rejected?
2. **Group bonus definition.** Defaulted to: group of at least 3, at least 75% of current members with a result for the same game and game-day, +25% on those results, group scope only. Right threshold, right base (per game vs any game), and should it apply to the global board?
3. **Clan aggregate.** Sum favours big groups; per-member average is the alternative (`CLANS.aggregate`). Group size caps would also blunt it.
4. **Streak rules.** Any accepted result on a day counts, regardless of game. Should it require specific games, or give bonus points for long streaks?
5. **Per-game weights** are all 1 and the curves are first guesses; the dev owns real values. NYT Crossword difficulty varies by weekday and has one curve.
6. **Unverified formats.** Globle, NYT Mini and NYT Crossword share text, Worldle's emoji body, and the whole Noillirk/Minellion/Cut the Shape/Poople/Minute Cryptic family are guesses or generic until someone pastes real share text. Krillion is parsed from one real sample: its epoch (#1 = 2026-07-16), the 700 plausibility limit, and what the emoji mean are unconfirmed, so re-check when more shares arrive. Worldle's epoch rests on one third-party page.
7. **Reset rules for the NYT crosswords.** Reporting says the Mini rolls over at 10pm US Eastern on weekdays (not local midnight), but `ResetRule` only has `LOCAL_MIDNIGHT | UTC_AT`; both are `LOCAL_MIDNIGHT` for now. They also only validate a puzzle when the text carries a date.
8. **Replays.** The +-1 day tolerance lets a player submit yesterday's puzzle and fill yesterday's streak day retroactively. Set `PUZZLE_DAY_TOLERANCE` to 0 to forbid, at the cost of skewed-timezone false rejects.
9. **Group bonus uses current membership**, not membership at play time.
10. **`duplicate`/`ALREADY_SUBMITTED`.** The spec used to return `accepted: false, reason: ALREADY_SUBMITTED` for duplicates; it is now `accepted: true, duplicate: true` and the reason was removed. Android should be told.
11. **Board windows** use submission time in UTC; a player in a far-east timezone can see an early-morning result count toward the previous UTC day.
12. **Handled: clan board `me` and "which clans are mine".** `GET /leaderboards/clans` now returns `isMine` on every entry and a top-level `me` (the caller's best-ranked clan with its real rank, or null), mirroring the players board, so Android can pin a clan outside the top N. Membership is current membership; a caller in several clans gets the best-ranked one in `me`.
13. **Handled: timezone disagreement between results and chat.** Chat unlock reads the profile timezone while `POST /results` / `GET /results/today` accepted a per-request `timezone`, so the two could disagree about "today". Now a valid IANA `timezone` on either endpoint that differs from the stored profile timezone is saved to the profile (`resolveTimezone` in `modules/results/service.ts`), so both read the same value. An invalid zone is ignored and never fails the request (`PATCH /me` still rejects one with 400). A client that sends a temporary zone (travelling, say) therefore changes the profile; send it only when the device zone really changed.
14. **Handled: leaving a group.** `POST /groups/{id}/leave` exists, with creator hand-off to the earliest-joined remaining member and deletion of an emptied group (see "Decisions to review"). Open: should a creator be able to leave while others remain without choosing the successor, and should there be a kick endpoint?
15. **Handled: per-member progress in the group view.** `GroupMember.doneToday` gives each member's finished-game count for their own current game-day, so the group screen no longer needs a call per member. `doneToday`, `GET /groups/{id}/today` (`done`, `membersDone`) and chat unlock now share one rule (`completedGamesToday` / `hasResultFor` in `modules/results/service.ts`), and all follow `UNPARSEABLE_COUNTS_AS_DONE`. The group bonus and clan streak days (`scoreGroups`) also ignore placeholder rows when the flag is off.
