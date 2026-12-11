# Android v1 checklist

What's left to ship the Android app for v1. Tick items as they land and link the PR. Anything blocked names the owner it's waiting on.

Status keys: `[x]` done · `[~]` in progress · `[ ]` open · **BLOCKED(@owner)** can't finish without them.

## 0. Baseline

- [x] Scaffold builds (`assembleDebug`) and unit tests pass locally and in CI (2026-12-11)

## 1. Unblocked: build against fakes now, swap in the real API later

Each item ships with an in-memory fake behind a repository interface, so the backend can replace it one endpoint at a time.

### Auth and session
- [ ] `AuthRepository` (start → verify OTP → session; sign out), fake accepts any 6-digit code
- [ ] Session persisted (DataStore) so relaunch skips sign-in; start destination follows session
- [ ] Two-step sign-in screen: email → code, with resend and error states
- [ ] Profile screen: display name, streak, total points, sign out

### Result capture outside the WebView
- [ ] Android share target: `ACTION_SEND text/plain` opens the app with the shared text
- [ ] "Paste result" flow from the clipboard (same intake screen as the share target)
- [ ] `ShareTextGameMatcher`: guess which game a share text belongs to (unit tested per game); ask the user when unsure
- [ ] "Open in browser" (Custom Tab) on the game screen for games the WebView can't handle (logins, NYT subscription), with share-back via the share target

### Game WebView hardening
- [ ] System back goes back in WebView history before leaving the screen
- [ ] Loading progress, offline/error state with retry, pull to refresh or reload action
- [ ] Persist cookies/storage so game progress and logins survive relaunch (`CookieManager` flush, DOM storage)
- [ ] External links (outside the game's host) open in a Custom Tab, not inside the game

### Groups and clans
- [ ] Create group: name + pick games (creator chooses)
- [ ] Join group by invite code; share invite via the Android share sheet
- [ ] Group detail: members, today's progress per game ("4/6 done", drives the group bonus UI), group leaderboard
- [ ] Clan toggle (appear on the global board as a clan); creator-only game list edit

### Leaderboards and streaks
- [ ] Period tabs: day / week / all
- [ ] Players / clans / my group boards
- [ ] Highlight the current user's row; show streak days

### Today screen
- [ ] Today = games from all my groups, with done state, my streak, and group progress per game

### Post-game chat
- [ ] `ChatRepository` with a message `Flow` (fake simulates incoming messages)
- [ ] Scope toggle: group / global; locked state until that game is done today
- [ ] Send message, list newest at bottom, basic timestamps

### Quality
- [ ] ViewModel unit tests (`kotlinx-coroutines-test`) for each screen with state
- [ ] Lint clean (`./gradlew lintDebug`) and wired into CI
- [ ] Every screen has a loading, empty and error state

## 2. Blocked on Backend — @Kai

- [ ] **BLOCKED(@Kai)** Backend stack + `backend/api/openapi.yaml`
- [ ] **BLOCKED(@Kai)** HTTP client (Retrofit or Ktor + kotlinx.serialization), auth header, base URL per build type
- [ ] **BLOCKED(@Kai)** Replace fakes endpoint by endpoint: auth, games, groups, results, leaderboards, chat
- [ ] **BLOCKED(@Kai)** Offline-safe result submission: persist pending results, retry with WorkManager; idempotency on the server
- [ ] **BLOCKED(@Kai)** Realtime chat transport (WebSocket / SSE / hosted)
- [ ] **BLOCKED(@Kai)** Per-game day boundaries (`resetRule`) for "today" and streak display
- [ ] **BLOCKED(@Kai)** Push: `POST /devices` + FCM ("your group is 4/6 done", chat replies); needs a Firebase project
- [ ] **BLOCKED(@Kai)** Invite links: `/join/:code` domain → Android App Links (`assetlinks.json`)

## 3. Blocked on design — @Mohikshit

- [ ] **BLOCKED(@Mohikshit)** Design tokens in `design/tokens/` → replace placeholder theme
- [ ] **BLOCKED(@Mohikshit)** Screen specs (remove `PlaceholderNote`s), motion, leaderboard/streak/chat visuals
- [ ] **BLOCKED(@Mohikshit)** App icon and splash

## 4. Games — verify capture on a real device

The share hook only matters if each game's Share button reaches it. Needs a phone or emulator; record results in `docs/games.md`.

- [ ] Wordle · Connections · NYT Mini · NYT Crossword (login) · Globle · Worldle
- [ ] Krillion · Noillirk · Minellion · Minute Cryptic · Poople
- [ ] **BLOCKED(@Mohikshit)** Cut the Shape (which game?) · **BLOCKED(@all)** neal.fun (which games?)

## 5. Release

- [ ] Final `applicationId` and app name (owner decision, @Letsbecool)
- [ ] Release signing (keystore kept out of git; CI secret)
- [ ] R8/ProGuard rules verified on a release build (WebView JS bridge must survive minification)
- [ ] Versioning (`versionCode` from CI)
- [ ] Privacy policy + Play Data safety form (email, share text, chat)
- [ ] Crash reporting choice
- [ ] Play Console internal testing track
