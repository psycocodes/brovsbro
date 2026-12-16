# android/

**Owner:** Letsbecool. Kotlin + Jetpack Compose, single activity.

## Run

Open the `android/` folder (not the repo root) in Android Studio, or:

```sh
cd android
./gradlew assembleDebug          # APK in app/build/outputs/apk/debug/
./gradlew testDebugUnitTest      # JVM unit tests
```

Needs JDK 17+ and Android SDK 37.2. CI (`.github/workflows/android.yml`) builds every push that touches `android/`, runs the unit tests and `lintDebug` (must have no errors; warnings are tolerated), and uploads the debug APK as an artifact.

## Toolchain

| | Version | Note |
|---|---|---|
| Gradle | 9.6.0 | wrapper |
| AGP | 9.4.1 | built-in Kotlin: **don't** add `org.jetbrains.kotlin.android` |
| Kotlin / Compose compiler plugin | 2.4.21 | the plugin version must equal the Kotlin version |
| Compose BOM | 2026.11.01 | |
| compileSdk / targetSdk / minSdk | 37.2 / 36 / 26 | current AndroidX needs compileSdk 37.1+ |

All versions live in `gradle/libs.versions.toml`.

## Code map (`app/src/main/java/com/brovsbro/app/`)

```
BroVsBroApp.kt         Application; creates AppContainer
MainActivity.kt        edge-to-edge, sets BroVsBroTheme + nav host
di/AppContainer.kt     manual DI; fakes by default, Remote* repositories when BuildConfig.API_BASE_URL is set
data/model/            client models (mirror the backend contract)
data/repository/       interfaces: Auth, Chat, Game, Group, Leaderboard, Result
data/fake/             in-memory fakes so the UI runs without a backend (FakeAuthRepository: any 6-digit code works)
data/remote/           the real backend client (see "Talking to the backend")
data/session/          SessionStore: DataStore-persisted token + user; shared by the fake and real auth repos
game/                  the core bit: WebView that captures share-button results
  ShareHookScript.kt     JS injected at document start (navigator.share + clipboard hooks)
  ResultCaptureBridge.kt @JavascriptInterface → main thread → CapturedResult
  ResultDeduper.kt       one Share tap can fire multiple hooks; dedupe + size cap (unit tested)
  GameWebView.kt         Compose wrapper around WebView: back = WebView history, progress bar,
                         error + Retry, persistent cookies, off-site links -> Custom Tab
  GameWebViewState.kt    hoisted state/controls (progress, error, canGoBack, reload, goBack)
  GameNavigationPolicy.kt same-site check (registrable domain) for main-frame navigations (unit tested)
  ExternalBrowser.kt     opens a URL in a Chrome Custom Tab (androidx.browser)
  ShareTextGameMatcher.kt share text -> matching game id(s) + confidence (unit tested)
  ResultText.kt          trim/cap rules + share-intent text extraction (unit tested)
feature/               one package per screen: auth, profile, today, game, chat, groups, leaderboard, submit
  submit/                "Submit result" screen + ViewModel, Paste button, share-intent inbox
ui/                    theme (PLACEHOLDER until design tokens), navigation, shared components
```

## Groups and Today

- `data/model/GroupModels.kt`: `GroupDetail`, `GroupMember`, `GroupTodayProgress`, `GroupException`, invite-code helpers. `GroupSummary` stays in `Models.kt`.
- `data/fake/FakeGroupRepository.kt`: mutable in-memory groups. Seed invite codes: `H4B7KQ` (Hostel 4B, joined, clan), `LAB2XZ` (Lab partners, I created it), `OWL9PN` (Night Owls, not joined: try "Join with code"). Today progress for me follows `ResultRepository.completedToday`.
- **Invite links.** The invite share text is `Join my Bro vs Bro group: CODE`, plus a `<API_BASE_URL>/join/CODE` line when the app is built against a backend. That page links to `brovsbro://join/CODE`: `MainActivity` has a `VIEW` intent filter for it (scheme `brovsbro`, host `join`), handled in `onCreate` and `onNewIntent`. The code goes through `IncomingInviteInbox` (buffered, like the share target) and `BroVsBroNavHost` opens `group-join?code=CODE` once signed in, with the code prefilled (the player still taps Join). Test it: `adb shell am start -a android.intent.action.VIEW -d brovsbro://join/OWL9PN`.
- **Group detail** (creator): rename, clan toggle, edit games. Anyone can leave; on the real API `POST /groups/{id}/leave` (204; 404 = not found / not a member) passes the creator role on if the creator leaves, so the contract no longer forbids it (the UI and the fake still only offer Leave to non-creators). Members show `doneToday` ("N/M games today") from the API.
- `feature/groups/`: list, create, join, detail (one ViewModel each; `GroupError` maps `GroupException`). Routes: `group-create`, `group-join`, `group/{groupId}`.
- `feature/today/TodayViewModel.kt`: union of my groups' games (full catalog if none) + best group progress per game + streak. The client only displays counts ("4/6 done"); the group bonus rule lives on the backend.
- Screens refresh on resume (`LifecycleResumeEffect`), so changes made on other screens show up.

## Chat and leaderboards

Models follow `backend/api/openapi.yaml`; timestamps are epoch millis, parsed from the ISO `createdAt` by the HTTP layer.

- `data/model/ChatModels.kt`, `data/repository/ChatRepository.kt`: `messages(gameId, scope, groupId?): Flow<List<ChatMessage>>` (oldest first, live), `loadOlder(..., before)` (`ChatPage`, newest first, `nextBefore` cursor; `before = null` continues from the oldest message the flow emitted), `send(...)`, typed `ChatException.Locked` (`CHAT_LOCKED`) / `NotMember` / `RateLimited` / `Network`. Real impl: first REST page + WebSocket `message` frames.
- `data/fake/FakeChatRepository.kt`: seeds 12 messages per room, enforces the lock via `ResultRepository.completedToday` (and group membership), simulates an incoming message every 20 s while the flow is collected, `receive(...)` for tests.
- `feature/chat/`: `ChatViewModel` (scope Group/Global, group picker = my groups that play this game, locked state, send, incoming, load older), `ChatScreen` (locked state has "Play now"), `ChatTime.kt` (relative time), `ChatErrors.kt`. Max 500 characters in the client (the contract allows 1000).
- `data/model/LeaderboardModels.kt`: `Period` (day/week/all), `PlayerLeaderboard {period, entries, me}`, `ClanLeaderboard {period, entries}`. `LeaderboardRepository`: `players(period)`, `clans(period)`, `groupBoard(groupId, period)`. `FakeLeaderboardRepository` (own file) puts me at rank 57 so the pinned row is exercised.
- `feature/leaderboard/`: `LeaderboardViewModel` (tab x period x group selection, generic `BoardRow`), `LeaderboardScreen` (my row highlighted, pinned at the bottom when off-screen). The clan board carries `isMine` per entry and a top-level `me` (my best clan, real rank), used for the highlight and the pinned row.

## Auth and session

`AuthRepository.session` drives navigation: the platform splash screen (`core-splashscreen`, theme `Theme.BroVsBro.Starting`; `MainActivity` calls `installSplashScreen().setKeepOnScreenCondition { !sessionRestored }`) stays up until `sessionRestored` (the DataStore read finished), so a signed-in user never sees an empty frame or Sign-in flash. `BroVsBroNavHost` keeps a blank-frame guard as a safety net (the first composition can run before the restore, and the start destination is picked once), starts on Today if signed in and Sign-in otherwise, and reacts to later changes (sign-in lands on Today; sign-out clears the whole back stack to Sign-in). Screens never navigate on auth success/failure themselves. The splash icon and colour are the placeholder launcher mark until design hands over the real asset.

**Backup.** `allowBackup` stays on, but the session token (DataStore `session`) and the offline results queue (`pending_results`) are excluded from cloud backup and device transfer: `res/xml/data_extraction_rules.xml` (API 31+) and `res/xml/backup_rules.xml` (older). If you add another DataStore with credentials, add it to both files.

**Sign-in errors.** `AuthException.RateLimited` shows "Too many codes requested. Try again in N min" (from `Retry-After`; "in a few minutes" when the server did not say).

### Google sign-in

Optional, off by default. With `brovsbro.googleWebClientId` set, the sign-in screen shows one main action, "Continue with Google", and the email-code flow becomes a small "Use an email code instead" link that exists **only in debug builds** (release builds are Google-only). Without it the screen is the email-code flow, exactly as before.

**How it works.**

1. `feature/auth/GoogleSignInClient.kt`: `GoogleSignInClient.signIn()` returns a typed `GoogleSignInResult` (`Success(idToken)`, `Cancelled`, `NoAccount`, `Failed`). `CredentialManagerGoogleSignInClient` implements it with AndroidX Credential Manager and `GetSignInWithGoogleOption` (the explicit button flow, not One Tap), passing `BuildConfig.GOOGLE_WEB_CLIENT_ID` as the server client id. It needs an Activity context, so `SignInScreen` builds one per composition (`AppContainer.googleSignInClient(context)`) and hands it to `SignInViewModel.signInWithGoogle(client)`; the ViewModel never holds the Activity.
2. `AuthRepository.signInWithGoogle(idToken)`. Remote: `POST /auth/google {idToken}` returns `{token, user}` like `/auth/verify`, then the same post-sign-in work (session saved, time zone sent). It is a login call: no bearer token, and a 401 never clears a session. Errors: 401 `INVALID_GOOGLE_TOKEN` -> `AuthException.InvalidGoogleToken`, 503 `GOOGLE_NOT_CONFIGURED` -> `AuthException.GoogleNotConfigured`, IO -> `Network`. Fake (no `apiBaseUrl`): reads `email` and `name` from the id token's payload **without verifying it** (`data/fake/FakeGoogleToken.kt`), so a fake-data build works with a real Google account; never use that parser for real auth.
3. UI: a cancelled sheet is silent. No Google account, a failed sheet, offline, and "not set up on the server" each show a short message; the button is disabled and a spinner shown while a request runs, so double taps do nothing.
4. Sign out (`ProfileViewModel.signOut`) also calls `CredentialManager.clearCredentialState` via `AppContainer.clearGoogleCredentialState()` (fire-and-forget on the app scope, failures ignored), so the next sign-in can pick another account.
5. R8: no rules to add. `credentials-play-services-auth` ships the keep rule Credential Manager needs; re-check the AARs' `proguard.txt` when bumping `credentials` / `googleid` in `gradle/libs.versions.toml`.

**Build config.** Put the id in `android/local.properties` (git-ignored) or pass it with `-P`; don't commit a real value (it is not a secret, but keeps forks and environments separate):

```sh
./gradlew installDebug -Pbrovsbro.apiBaseUrl=http://10.0.2.2:3000 -Pbrovsbro.googleWebClientId=1234-abc.apps.googleusercontent.com
```

It is a compile-time constant like the API URL: rebuild after changing it.

**Google Cloud setup** (one project, *APIs & Services > Credentials*; the OAuth consent screen must be configured first, and while it is in "Testing" only listed test users can sign in):

1. Create an OAuth client of type **Web application**. Its client id is the one that goes in `brovsbro.googleWebClientId` **and** in the backend's `GOOGLE_CLIENT_IDS` (the id token's audience is the web client, which is how the backend verifies it).
2. Create an OAuth client of type **Android** with package name `com.brovsbro.app` and the **SHA-1 of the certificate that signs the APK**. Its id is not used in code; Google matches the app by package name plus SHA-1. Add one Android client per signing key (your debug key, each teammate's debug key, the release key).

**Debug SHA-1.** Either of:

```sh
cd android && ./gradlew signingReport            # look for Variant: debug, SHA1
keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android
```

(On Windows the keystore is `%USERPROFILE%\.android\debug.keystore`.) Every machine has its own debug keystore, so each developer's SHA-1 must be registered as its own Android client. A new key can take a few minutes to take effect.

**APKs built by CI will not work with Google sign-in.** The CI runner generates a fresh debug keystore on every run, so its SHA-1 is not registered and Google answers with a generic failure ("Google sign-in didn't work"). Test Google sign-in with a build signed by a registered key (your own debug build, or a release build signed with the registered release key); the CI artifact is fine for the email-code flow.

**What cannot be checked without real ids.** The account sheet, the id token's contents, and `POST /auth/google` against a real backend. Everything else (ViewModel, repositories, error mapping, token parsing) is covered by unit tests; `NoCredentialException` is what Credential Manager reports for "no Google account on the device", so verify that message on a device without one.

## Talking to the backend

By default the app runs on in-memory fakes. To use the real API, point it at a backend:

```sh
# terminal 1: the backend (Node 24; login codes are printed in its log)
cd backend && npm install && npm run dev        # http://localhost:3000

# terminal 2 (or Android Studio): build with the base URL
cd android
./gradlew installDebug -Pbrovsbro.apiBaseUrl=http://10.0.2.2:3000
```

Or put `brovsbro.apiBaseUrl=http://10.0.2.2:3000` (and optionally `brovsbro.googleWebClientId=...`, see [Google sign-in](#google-sign-in)) in `android/local.properties` (git-ignored) and build as usual. `10.0.2.2` is the host machine as seen from the Android emulator. On a real phone use `adb reverse tcp:3000 tcp:3000` and `http://localhost:3000`, or the machine's LAN address. Debug builds allow cleartext HTTP/WS only to `10.0.2.2` and `localhost` (`app/src/debug/res/xml/network_security_config.xml`); anything else, and every release build, needs HTTPS.

**How the switch works.** `BuildConfig.API_BASE_URL` is the Gradle property without a trailing `/`. `AppContainer` binds the `Remote*` repositories when it is non-empty and the `Fake*` ones when it is empty (the default, so a plain checkout builds and runs with no backend). It is all-or-nothing on purpose: the fakes depend on each other (chat locks, group progress). It is a compile-time constant, so rebuild after changing it.

**Code map (`data/remote/`).**

```
Dtos.kt, WsFrames.kt      @Serializable wire types, one per schema in backend/api/openapi.yaml
ApiMappers.kt             DTO -> domain (ISO timestamps -> epoch millis, isMine/createdByMe from the session user),
                          ApiJson (the one Json config), CapturedResult -> request
BroVsBroApi.kt            Retrofit interface (one method per operation) + ApiClient (OkHttp/Retrofit setup)
AuthInterceptor.kt        Authorization: Bearer from the session; 401 on a token-bearing call -> sign out
ApiErrors.kt              apiCall { }: HttpException/IOException -> ApiException.Http(status, code, Retry-After) / .Io
ErrorMapping.kt           ApiException -> AuthException / GroupException / ChatException / ... (typed, per call)
Remote*Repository.kt      Auth, Game (catalog cached in memory), Group, Leaderboard, Result, Chat
ChatSocket.kt             one shared WebSocket: auth frame, subscribe per collected room, ping, backoff reconnect
PendingResults.kt         offline queue (DataStore) + WorkManager retry (network-connected) for POST /results
```

- **Auth.** The interceptor reads the token from `RemoteAuthRepository.session`. A 401 on a call that carried a token (not login calls) clears the session, which sends the nav host to Sign-in; a late 401 for an old token is ignored. After sign-in, and on app start with a stored session, the device's IANA time zone goes out with `PATCH /me`; `POST /results` and `GET /results/today` send it too.
- **Errors.** Every non-2xx body is `{error:{code,message}}`; repositories turn it into the typed exceptions the screens already handle (`CHAT_LOCKED` -> `ChatException.Locked`, `RATE_LIMITED` -> `RateLimited(retryAfter)`, ...). IO failures and unreadable bodies become the `Network` variants; unexpected statuses (5xx) too.
- **Results.** `submit` returns a `SubmitOutcome` (`Accepted(score, duplicate, chatUnlocked)` or `QueuedOffline`; the submit screen shows "Submitted · 85 pts", "Already submitted" or "Saved — will send when you're back online", the game screen's done banner shows the points) and posts `{gameId, text, source, capturedAt, timezone}`, then refreshes `completedToday` from `GET /results/today` (also on sign-in and on a `chat_unlocked` frame). `accepted: false` throws `ResultException.Rejected(reason)`. If the POST fails with an IO error the result goes into the pending queue (tied to the user) and `ResultSyncWorker` retries it once the network is back; `submit` then returns `SubmitOutcome.QueuedOffline`. The server is idempotent, so a retry after an unseen success is harmless.
- **Chat.** History is REST; the first page's `nextBefore` is remembered per room, so `loadOlder(before = null)` continues correctly. Live messages arrive over the shared socket and are merged by id (a `subscribed` confirmation, e.g. after a reconnect, re-reads the newest page to fill gaps). The socket exists only while a chat screen is collecting.
- **Tests** use MockWebServer (`mockwebserver3`, with its WebSocket support): `app/src/test/.../data/remote/`.

## How completion capture works

1. `GameWebView` loads the game URL and injects `ShareHookScript` before page scripts run (`WebViewCompat.addDocumentStartJavaScript`; falls back to injecting on page load on old WebViews).
2. The script defines `navigator.share` (WebView has none) and wraps clipboard writes. When the player taps the game's own Share button, the text goes to `window.BroVsBroBridge.onResult(text, source)`.
3. `GameViewModel` submits a `CapturedResult` → `ResultRepository` → (later) `POST /results`. The backend parses and scores it. The chat unlocks when the game id shows up in `completedToday`.

### Capture outside the WebView

Some results never pass through the game WebView: login-gated games opened in a Custom Tab (NYT Crossword), or text copied from a game's own app/site. Two entry points feed the same **Submit result** screen (`feature/submit/`):

1. **Share target.** `MainActivity` accepts `ACTION_SEND` `text/plain` (`launchMode="singleTop"`; handled in `onCreate` and `onNewIntent`). The text is posted to `AppContainer.incomingResults` (a buffered inbox, so a cold start still delivers) and `BroVsBroNavHost` opens the screen with source `SHARE_INTENT`.
2. **Paste.** The "Paste result" button on Today reads the clipboard (empty clipboard shows a toast) and opens the screen with source `PASTE`. This is the main path on iPhone-like flows and whenever sharing is awkward.

`ShareTextGameMatcher` pre-selects the game from share formats (Wordle, Connections, Worldle, Globle, NYT Mini/Crossword) and from URL/name mentions checked against the catalog. One clear winner is auto-selected; otherwise the player picks. The text is sent raw as a `CapturedResult`; the backend still parses and validates. After submit the screen offers "Open chat".

The game screen's overflow menu has **Open in browser** (Custom Tab) and **Reload**. After opening the browser a one-line hint reminds the player to tap the game's Share button and pick Bro vs Bro.

WebView rules (`GameWebView`): back walks WebView history first; main-frame navigation to a different registrable domain than the game (e.g. Google sign-in, social links) opens in a Custom Tab, except server redirects during the first load; cookies are persisted (`flush()` on pause/dispose). `ShareHookScript` is unchanged.

## Conventions

- New screen: `feature/<name>/<Name>Screen.kt` (+ a ViewModel if it has state), a route in `ui/navigation/Routes.kt`, and wiring in `BroVsBroNavHost`.
- No hardcoded scoring, weights or streak rules: those come from the backend.
- No visual patterns without a design spec; use `PlaceholderNote` to mark temporary UI.

## Next up

- [x] Real API client (`data/remote/`); remaining: verify on a device against a running backend.
- [ ] Replace the placeholder theme with tokens from `design/tokens/`.
- [ ] Notifications (FCM) for "your group is 4/6 done".
