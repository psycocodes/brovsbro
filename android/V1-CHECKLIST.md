# Android v1 checklist

What's left to ship the Android app for v1. Tick items as they land and link the PR. Anything blocked names the owner it's waiting on.

Status keys: `[x]` done · `[~]` in progress · `[ ]` open · **BLOCKED(@owner)** can't finish without them.

## 0. Baseline

- [x] Scaffold builds (`assembleDebug`) and unit tests pass locally and in CI (2026-12-11)
- [x] Wave 1 (all fake-backed features) on `android/v1`: APK builds, 116 unit tests pass (2026-12-11)
- [x] Wave 2 (real API client) on `android/v1`: APK builds, 198 unit tests pass (2026-12-11)

## 1. Unblocked: build against fakes now, swap in the real API later

Each item ships with an in-memory fake behind a repository interface, so the backend can replace it one endpoint at a time.

### Auth and session
- [x] `AuthRepository` (start → verify OTP → session; sign out), fake accepts any 6-digit code
- [x] Session persisted (DataStore) so relaunch skips sign-in; start destination follows session
- [x] Two-step sign-in screen: email → code, with resend and error states
- [x] Profile screen: display name, streak, total points, sign out
- [x] Google sign-in, app and backend (`POST /auth/google`)
- [ ] **BLOCKED(@Letsbecool)** Google Cloud OAuth clients (one Web, one Android), then test a real sign-in; steps in `android/README.md`

### Result capture outside the WebView
- [x] Android share target: `ACTION_SEND text/plain` opens the app with the shared text
- [x] "Paste result" flow from the clipboard (same intake screen as the share target)
- [x] `ShareTextGameMatcher`: guess which game a share text belongs to (unit tested per game); ask the user when unsure
- [x] "Open in browser" (Custom Tab) on the game screen for games the WebView can't handle (logins, NYT subscription), with share-back via the share target

### Game WebView hardening
- [x] System back goes back in WebView history before leaving the screen
- [x] Loading progress, offline/error state with retry, pull to refresh or reload action
- [x] Persist cookies/storage so game progress and logins survive relaunch (`CookieManager` flush, DOM storage)
- [x] External links (outside the game's host) open in a Custom Tab, not inside the game

### Groups and clans
- [x] Create group: name + pick games (creator chooses)
- [x] Join group by invite code; share invite via the Android share sheet
- [x] Group detail: members, today's progress per game ("4/6 done", drives the group bonus UI), group leaderboard
- [x] Clan toggle (appear on the global board as a clan); creator-only game list edit

### Leaderboards and streaks
- [x] Period tabs: day / week / all
- [x] Players / clans / my group boards
- [x] Highlight the current user's row; show streak days

### Today screen
- [x] Today = games from all my groups, with done state, my streak, and group progress per game

### Post-game chat
- [x] `ChatRepository` with a message `Flow` (fake simulates incoming messages)
- [x] Scope toggle: group / global; locked state until that game is done today
- [x] Send message, list newest at bottom, basic timestamps

### Quality
- [ ] Matcher: add real share-format signatures for Krillion, Minellion, Poople, Noillirk, Cut the Shape, Minute Cryptic (URL/name match only today)
- [ ] `GameViewModel` unit tests (the other main ViewModels have them)
- [x] `lintDebug` has no errors and runs in CI (warnings remain)
- [x] A crashed game page shows an error with Retry instead of closing the app
- [x] Session token and offline result queue excluded from backups
- [x] Platform splash screen (`core-splashscreen`) to cover session restore
- [x] Invite deep link: `brovsbro://join/CODE` (custom scheme, matches the backend `/join/:code` page) opens the join screen prefilled
- [x] Group rename (creator only)
- [ ] Let a group's creator leave (the backend hands the group over; the app only offers Leave to non-creators)
- [ ] Every screen has a loading, empty and error state

## 2. Backend (built by Letsbecool + Claude with Kai's go-ahead, 2026-12-11)

Merged in PR #2 (2026-12-16): TypeScript + Fastify + Postgres (Drizzle), PGlite for dev/tests. Kai OK'd the merge; the rules below are still open.

### Backend
- [x] Scaffold, `backend/api/openapi.yaml` (full contract), DB schema, OTP auth, `/me`, `/games`, groups (31 tests)
- [x] Results: accept `source` values `WEB_SHARE | CLIPBOARD | MANUAL | PASTE | SHARE_INTENT` (Android sends all five)
- [x] Results: per-game share-text parsers, today's-puzzle validation, idempotency, scoring with config weights (formats verified: Wordle, Connections; others best-guess or generic)
- [x] Streaks, group bonus (rule is configurable; **@Kai** to define "most of a group plays at once"), per-game `resetRule`
- [x] Leaderboards: players / clans / group × day / week / all
- [x] Chat: REST history + WebSocket, unlock only after an accepted result; `POST /devices` (no sending yet) (66 tests)
- [x] `/join/:code` invite page with `og:` tags
- [ ] CI job for `backend/` (typecheck + tests)
- [ ] **@Kai** answer the 11 open questions in `backend/README.md` (unparseable unlocks chat, group bonus rule, clan aggregate, NYT reset time, …)
- [ ] **BLOCKED(owner)** Real email provider for OTP (needs an account + API key)
- [ ] **BLOCKED(owner)** Hosting + managed Postgres (Railway / Render?)
- [ ] **BLOCKED(owner)** Push: Firebase project for FCM; `POST /devices` + sends

- [x] Contract asks from Android: `me`/`isMine` on the clan board; refresh `GET /results/today` on WS `chat_unlocked`
- [x] Wire chat unlock to the results game-day logic + push `chat_unlocked` on accept (150 backend tests)

### Android integration (unblocked once the spec lands)
- [x] HTTP client (Retrofit or Ktor + kotlinx.serialization) generated or hand-written from `openapi.yaml`; bearer token; base URL per build type
- [x] Replace fakes endpoint by endpoint: auth, games, groups, results, leaderboards, chat
- [x] Offline-safe result submission: persist pending results, retry with WorkManager
- [x] Realtime chat over the WebSocket
- [x] Contract gaps: `POST /groups/{id}/leave` + per-member `doneToday`, backend and Android
- [x] Return the submit outcome (score / duplicate / queued offline) to the UI instead of `Unit`
- [x] Sign-in: message for `AuthException.RateLimited` (429)
- [ ] End-to-end run on a device against `npm run dev` (`-Pbrovsbro.apiBaseUrl=http://10.0.2.2:3000`)
- [ ] Invite links → Android App Links (`assetlinks.json` on the backend domain)

## 3. Blocked on design — @Mohikshit

- [ ] **BLOCKED(@Mohikshit)** Design tokens in `design/tokens/` → replace placeholder theme
- [ ] **BLOCKED(@Mohikshit)** Screen specs (remove `PlaceholderNote`s), motion, leaderboard/streak/chat visuals
- [ ] **BLOCKED(@Mohikshit)** App icon and splash

## 4. On-device checks (no emulator here; needs a phone)

- [ ] Multi-line emoji share text survives the share target → submit screen (passed as an encoded nav arg)
- [ ] App shows up in the share sheet from Chrome Custom Tabs and the NYT app
- [ ] NYT login persists in the WebView; offline overlay + Retry; back walks WebView history
- [ ] `brovsbro://join/CODE` opens the join screen with the code filled in
- [x] Clipboard paste works on Android 13+ (Android 17)
- [ ] Share arriving while signed out waits until sign-in, then opens the submit screen

## 5. Games — verify capture on a real device

In a debug build, ⋮ → **Captured text (debug)** on the game screen shows and copies what the Share button produced.

The share hook only matters if each game's Share button reaches it. Needs a phone or emulator; record results in `docs/games.md`.

All 12 games open on a phone (2026-12-16). Share button captured so far:

- [x] Wordle · Krillion (Share and Copy)
- [ ] Connections · Globle · Worldle · Noillirk · Minellion · Minute Cryptic · Poople
- [ ] NYT Mini · NYT Crossword: both ask for a subscription; decide whether they stay in v1
- [ ] **BLOCKED(@Mohikshit)** Cut the Shape (which game?) · **BLOCKED(@all)** neal.fun (which games?)

## 6. Release

- [ ] Final `applicationId` and app name (owner decision, @Letsbecool)
- [ ] Release signing (keystore kept out of git; CI secret)
- [ ] R8/ProGuard rules verified on a release build (WebView JS bridge must survive minification)
- [ ] Versioning (`versionCode` from CI)
- [ ] Privacy policy + Play Data safety form (email, share text, chat)
- [ ] Crash reporting choice
- [ ] Play Console internal testing track
