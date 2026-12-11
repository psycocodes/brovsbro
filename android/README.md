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
  GameWebView.kt         Compose wrapper around WebView
feature/               one package per screen: auth, profile, today, game, chat, groups, leaderboard
ui/                    theme (PLACEHOLDER until design tokens), navigation, shared components
```

## Auth and session

`AuthRepository.session` drives navigation: `BroVsBroNavHost` shows a blank frame until `sessionRestored` (the DataStore read finished), starts on Today if signed in and Sign-in otherwise, and reacts to later changes (sign-in lands on Today; sign-out clears the whole back stack to Sign-in). Screens never navigate on auth success/failure themselves.

## How completion capture works

1. `GameWebView` loads the game URL and injects `ShareHookScript` before page scripts run (`WebViewCompat.addDocumentStartJavaScript`; falls back to injecting on page load on old WebViews).
2. The script defines `navigator.share` (WebView has none) and wraps clipboard writes. When the player taps the game's own Share button, the text goes to `window.BroVsBroBridge.onResult(text, source)`.
3. `GameViewModel` submits a `CapturedResult` → `ResultRepository` → (later) `POST /results`. The backend parses and scores it. The chat unlocks when the game id shows up in `completedToday`.

## Conventions

- New screen: `feature/<name>/<Name>Screen.kt` (+ a ViewModel if it has state), a route in `ui/navigation/Routes.kt`, and wiring in `BroVsBroNavHost`.
- No hardcoded scoring, weights or streak rules: those come from the backend.
- No visual patterns without a design spec; use `PlaceholderNote` to mark temporary UI.

## Next up

- [ ] Real API client once `backend/api/openapi.yaml` exists (replace fakes one by one).
- [ ] Register as an Android share target (`ACTION_SEND text/plain`) for games opened in a Custom Tab (e.g. login-gated games like GeoGuessr if it returns, since Google login is blocked in WebViews).
- [ ] Replace the placeholder theme with tokens from `design/tokens/`.
- [ ] Notifications (FCM) for "your group is 4/6 done".
