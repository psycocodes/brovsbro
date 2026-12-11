# android/

**Owner:** Letsbecool. Kotlin + Jetpack Compose, single activity.

## Run

Open the `android/` folder (not the repo root) in Android Studio, or:

```sh
cd android
./gradlew assembleDebug          # APK in app/build/outputs/apk/debug/
./gradlew testDebugUnitTest      # JVM unit tests
```

Needs JDK 17+ and Android SDK 37.2. CI (`.github/workflows/android.yml`) builds every push that touches `android/` and uploads the debug APK as an artifact.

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
di/AppContainer.kt     manual DI; currently binds fakes → swap per endpoint as the API lands
data/model/            client models (mirror the expected backend contract)
data/repository/       interfaces: Auth, Game, Group, Leaderboard, Result
data/fake/             in-memory fakes so the UI runs without a backend (FakeAuthRepository: any 6-digit code works)
data/session/          SessionStore: DataStore-persisted token + user; reused by the real auth repo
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
- `feature/groups/`: list, create, join, detail (one ViewModel each; `GroupError` maps `GroupException`). Routes: `group-create`, `group-join`, `group/{groupId}`.
- `feature/today/TodayViewModel.kt`: union of my groups' games (full catalog if none) + best group progress per game + streak. The client only displays counts ("4/6 done"); the group bonus rule lives on the backend.
- Screens refresh on resume (`LifecycleResumeEffect`), so changes made on other screens show up.

## Auth and session

`AuthRepository.session` drives navigation: `BroVsBroNavHost` shows a blank frame until `sessionRestored` (the DataStore read finished), starts on Today if signed in and Sign-in otherwise, and reacts to later changes (sign-in lands on Today; sign-out clears the whole back stack to Sign-in). Screens never navigate on auth success/failure themselves.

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

- [ ] Real API client once `backend/api/openapi.yaml` exists (replace fakes one by one).
- [ ] Replace the placeholder theme with tokens from `design/tokens/`.
- [ ] Notifications (FCM) for "your group is 4/6 done".
