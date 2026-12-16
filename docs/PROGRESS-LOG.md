# Progress Log

Shared log for everyone working on Bro vs Bro: humans **and** their agents. Read the latest entries before starting work; add one when you finish a session.

## Rules

- **Newest entry at the top**, directly under "Entries".
- One entry per work session, per person. Keep it short; link PRs/files instead of pasting them.
- Agents: write the entry on the human's behalf and name both (e.g. `Letsbecool + Claude`).
- Anything that needs someone else goes under **Needs** with an `@owner` tag (Kai, Mohikshit, Letsbecool) so it's greppable.
- Decisions also go into the root `CLAUDE.md` — this log records *when/why*, `CLAUDE.md` records *what is true now*.
- Don't rewrite other people's entries. Mark resolved items in your own new entry instead.

## Template

```md
### YYYY-MM-DD — <who> — <workstream>
**Done:** …
**Decisions:** … (also copied into CLAUDE.md)
**Needs:** @owner — …
**Next:** …
**Links:** PR #, files
```

## Entries

### 2026-12-16 — Letsbecool + Claude — First phone test, Google sign-in
**Done:**
- First run on a real phone (Nothing Phone, Android 17). All 12 games open. Wordle and Krillion shares are captured in the app; Paste and staying signed in work.
- Fixed two bugs found there: an ad with a bad certificate covered a working game with "The game didn't load" (Krillion), and games saw a screen height of 0, which broke Connections and Minellion.
- Google sign-in in the app and backend. Not tested with a real Google account: it needs OAuth client ids.
- Krillion share parser from two real shares. 450+ (the game's top tier) scores full marks.
**Decisions:** Google sign-in becomes the main method; email codes stay for development (also in CLAUDE.md).
**Needs:**
- @Kai — review `POST /auth/google` and the Krillion scoring. With Google sign-in we no longer need an email provider for v1.
- @Letsbecool — create the Google Cloud OAuth clients (steps in `android/README.md`).
- @all — NYT Mini now asks for a subscription, like the Crossword. Keep them in v1?
- @Mohikshit — is Cut the Shape really cutle.net? Its latest puzzle is from Sep 28.
**Next:** Collect real shares from the other games; run the app against the backend.
**Links:** `docs/games.md`, `android/V1-CHECKLIST.md`

### 2026-12-16 — Letsbecool + Claude — Backend merged, Android v1 polish
**Done:**
- Backend merged to `main` (PR #2) with Kai's OK. 166 tests.
- Since the entry below: both Android contract gaps are closed (`POST /groups/{id}/leave`, per-member `doneToday`).
- Android: score / already submitted / saved offline after submitting, `brovsbro://join/CODE` invite links, group rename, splash screen, session token kept out of backups, lint in CI, a crashed game page no longer closes the app, and a debug-only viewer for captured share text.
**Decisions:** Backend stack accepted by merging PR #2 (also in CLAUDE.md).
**Needs:**
- @Kai — the 11 open questions in `backend/README.md` are still open; current behaviour is the defaults listed there.
- @Kai / owner — email provider, hosting + Postgres, Firebase project.
- @Mohikshit — design tokens and screen specs; which game is Cut the Shape?
**Next:** First run on a real phone: check that each game's Share button is captured and collect real share texts.
**Links:** PR #2, `android/V1-CHECKLIST.md`

### 2026-12-11 — Letsbecool + Claude — Android v1 features + backend v1
**Done:**
- `android/V1-CHECKLIST.md`: the v1 checklist for Android (and the backend track). Tick items there as they land.
- Branch `android/v1`: sign-in by email code with a saved session, profile, Android share target + "Paste result" + game matcher, "Open in browser" (Custom Tab), hardened game WebView, groups/clans (create, join, detail, invite share), Today with group progress, post-game chat (group/global, locked until done), leaderboards (players/clans/group × day/week/all). Real API client (Retrofit + OkHttp WebSocket), offline result queue (WorkManager). Fakes stay the default; `-Pbrovsbro.apiBaseUrl=http://10.0.2.2:3000` switches to the real backend. APK builds, 198 unit tests pass. Not yet run on a device.
- Branch `backend/v1-proposal`: the backend, built with Kai's go-ahead. TypeScript + Fastify + Postgres (Drizzle), PGlite for dev/tests. Full contract in `backend/api/openapi.yaml`; every endpoint implemented: OTP auth, me, games, groups, results (per-game parsers, today's-puzzle check, idempotency), scoring, streaks, group bonus, leaderboards, chat (REST + WebSocket), devices, `/join/:code` page. 157 tests.
**Decisions:** Backend stack as above, built with Kai's go-ahead; Kai to review (also in CLAUDE.md).
**Needs:**
- @Kai — review `backend/v1-proposal`, especially the 13 "Open questions for Kai" in `backend/README.md`: does unparseable text / "I'm done" unlock chat and keep streaks (currently yes, flag `UNPARSEABLE_COUNTS_AS_DONE`), the group bonus rule (≥3 members, ≥75% play the same game that day, +25%, group scope only), clan aggregate (sum vs average), NYT reset time (10pm ET isn't expressible yet), first-guess weights/curves, unverified share formats.
- @Kai — contract gaps from Android: `POST /groups/{id}/leave`; per-member `doneToday` on `GroupMember`.
- @Kai / owner — email provider for OTP, hosting + managed Postgres, Firebase project for push.
- @Mohikshit — every screen carries `PlaceholderNote`s; design tokens and specs are the next thing the app needs.
**Next:** On-device test against a local backend; polish items in the checklist (splash, backup rules for the session token, invite deep link, lint in CI).
**Links:** `android/V1-CHECKLIST.md`, `backend/README.md`, `backend/api/openapi.yaml`

### 2026-12-10 — Letsbecool + Claude — Games list
**Done:** Applied the owner's games-list decisions across `CLAUDE.md`, `docs/games.md`, the web docs and `FakeGameRepository`.
**Decisions:** (also copied into CLAUDE.md)
- GeoGuessr deferred from v1 (moved to a Deferred section in `docs/games.md`; MANUAL signal and "I'm done" fallback code kept).
- No native iOS app. iPhone users use the web client; iOS Safari has no `share_target`, so "Paste result" is the primary capture method there.
- Crossword split into **NYT Mini** (free) and **NYT Crossword** (needs an NYT Games subscription).
- Minemillion is **Minellion** (minellion.io). Krillion's official site is krillion.io.
- Poople and neal.fun games are separate entries. neal.fun is not in `FakeGameRepository` until we know which games.
- Cut the Shape is kept but unidentified.
- Web stack decided: Vite + React + TypeScript PWA (`vite-plugin-pwa`), not Next.js; invite previews via a backend-served `/join/:code` page with `og:` tags.
**Needs:**
- @Mohikshit — what is Cut the Shape (site/game)?
- @all — which neal.fun games, if any?
**Next:** Verify share format and reset for Krillion, Noillirk, Minellion, Minute Cryptic; confirm the NYT Crossword daily URL.
**Links:** PR #1; `docs/games.md`

### 2026-12-10 — Letsbecool + Claude — Android / repo setup
**Done:** Set up the monorepo layout (`android/`, `backend/`, `web/`, `design/`, `docs/`). Scaffolded the Android app (Kotlin + Jetpack Compose, single-activity, placeholder screens, fake data, a game WebView that captures share-button results). Added CI that builds the Android app. Researched the web client and game-completion detection; wrote handouts for each workstream.
**Decisions:** Android stack = Kotlin + Jetpack Compose (owner-confirmed). Repo is a monorepo with one top-level folder per workstream.
**Needs:**
- @Kai — read `docs/handouts/backend.md`; confirm backend stack and the "share text as proof of completion" approach; own `POST /results`.
- @Mohikshit — read `docs/handouts/uiux.md`; design tokens + specs for the six placeholder screens.
- @all — the web client has no owner yet; see `docs/research/web-end.md`. Also confirm the game list ambiguities in `docs/games.md`.
**Next:** Wire Android to the real API once the contract exists; swap placeholder theme for design tokens.
**Links:** PR #1 (branch `setup/project-scaffold`)
