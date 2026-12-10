# Web client: research and recommendation

Status: **proposal**, 2026-12-10. The web workstream has no owner yet. Nothing here is decided until someone owns it and the team agrees. Record the decision in `CLAUDE.md`.

## TL;DR

1. **Don't embed the games on web. Link out.** Open each game in a new tab. Even where a site allows iframes, the browser's same-origin policy stops our page from reading anything inside the frame. So embedding gains nothing for detecting a finished game, and it breaks on sites that block framing.
2. **Proof of completion = the game's own share text, pasted back.** The player taps the game's Share button, comes back to our tab, and taps **"Paste result"**. Android gets the same text automatically through the WebView hook. Both send it to the same backend endpoint, which parses and scores it. One pipeline, two capture methods.
3. **Make the web app an installable PWA with a share target.** On Android Chrome the installed PWA appears in the system share sheet. A player in Chrome can then tap Share in Wordle → *Bro vs Bro*, with no copy-paste. Safari/iOS doesn't support this, so the paste flow stays as the fallback.
4. **The web client is the iOS path.** There is no native iOS app in v1 (decided 2026-12-10). iOS Safari doesn't support PWA `share_target`, so on iPhone the **"Paste result"** flow is the *primary* capture method, not a fallback. Make it prominent and fast on mobile Safari.
5. **Stack: Vite + React + TypeScript, PWA via `vite-plugin-pwa`** (decided 2026-12-10). Static hosting (Vercel or any static host). Typed API client generated from Kai's OpenAPI spec. Invite-link previews come from a tiny backend-served page (see below), not from server rendering.
6. **Later, optional:** a browser extension for desktop that auto-captures like the Android hook does.

## Why not embed (iframe)?

- Sites can forbid framing with the `X-Frame-Options` header or the CSP `frame-ancestors` directive. Only the site owner can change that.
- Even when framing works, the iframe is a different origin. Our page can't read its DOM, its share text or what it copies. So embedding only gets us "the game is visible inside our page". That isn't worth the breakage risk.
- **To verify per game** (run from any machine with normal internet):
  ```sh
  curl -sI https://www.nytimes.com/games/wordle/index.html | grep -iE "x-frame-options|content-security-policy"
  ```
  Repeat for each URL in `docs/games.md`.

Android is different: the native app owns the WebView, so it can inject a script into the game page (`android/.../game/ShareHookScript.kt`). That's why Android auto-captures and web doesn't.

## How each platform captures "done"

| Platform | How the game opens | How the result is captured | Strength |
|---|---|---|---|
| Android app | In-app WebView | Injected JS hooks `navigator.share` + clipboard → JS bridge | Automatic |
| Android app (fallback) | Custom Tab / browser (needed for Google-login sites) | Register the app as an Android share target (`ACTION_SEND text/plain`); player shares the result to Bro vs Bro | One tap |
| Web PWA on Android Chrome | New tab | PWA `share_target`: the player shares straight to the installed PWA | One tap |
| Web on iPhone (primary iOS path) / desktop | New tab | "Paste result" button (`navigator.clipboard.readText()` on click) + a text box fallback. On iPhone this is the main method. | Two taps |
| Any | — | "I'm done" button for games with no share output (e.g. login-gated games with no share output) | Honour system |

### Clipboard reading: what to expect

- `readText()` must run inside the click handler of our "Paste result" button.
- Chromium may show a small "Paste" confirmation. Firefox shows its own paste popup.
- Always also render a plain `<textarea>` so manual paste works when the API doesn't.

### Share target support

- `share_target` in the web app manifest works in Chromium browsers (Chrome, Edge, Samsung Internet, Opera). **Safari and iOS don't support it.**
- The app must be **installed** before it appears in the share sheet. So the web UI should nudge Android users to "Add to Home screen".

## Stack options considered

| Option | Verdict | Why |
|---|---|---|
| **Vite + React + TypeScript (PWA, `vite-plugin-pwa`)** | **Decided** | Simple, static hosting. Invite-link previews are handled by the backend serving a tiny HTML page at `/join/:code` with `og:` tags that redirects into the app. |
| Next.js + TypeScript | Not chosen | Anything Next would give us (e.g. invite-link previews) can be done with a little extra on Vite, as above. |
| Compose Multiplatform for Web (Kotlin/Wasm) | Not for v1 | Would share UI with Android (Kotlin/Wasm went stable in Kotlin 2.5.0), but it renders to a canvas: weaker accessibility, text selection and link previews; heavier first load; and the Android owner would end up owning web too. |
| Kotlin Multiplatform shared logic only | Not worth it | Parsing and scoring live on the backend, so there's little client logic to share. Share the **API contract** instead. |
| Flutter web | No | Same canvas issues; nobody on the team is using Flutter. |

## Shared contract

- Kai publishes `backend/api/openapi.yaml`.
- Web generates TypeScript types (e.g. `openapi-typescript`). Android generates or hand-writes Kotlin models from the same file.
- Design tokens from `design/tokens/*.json` feed both the Compose theme and the web's CSS variables.

## Risks and open questions

- **Terms of service:** we link out and only read text the player chose to share. We don't scrape or re-host games. Keep it that way.
- **Google Sign-In inside WebViews is blocked.** Games that need a login (e.g. GeoGuessr if it returns; deferred from v1) should open in a Custom Tab on Android, using the share-target fallback above.
- **Day boundaries differ per game.** Some reset at local midnight, some at a fixed UTC time (see `docs/games.md`). The backend must define "today" per game, or the web "Today" list and streaks will disagree with the game.
- **Cheating:** pasted text can be faked. For friend groups that's acceptable for v1. The backend can still reject wrong puzzle numbers and duplicates.
- **Realtime chat on web** depends on Kai's transport choice (WebSocket, SSE or a hosted service).

## Suggested first web milestones (for whoever owns it)

1. Vite + React + TypeScript app in `web/` with sign-in, Today list (links out) and the Paste result flow → `POST /results`.
2. PWA manifest + service worker + `share_target` → a `/share` route that posts the result.
3. Groups, leaderboards and chat, using the shared tokens.
4. Invite links with previews: the backend serves `GET /join/:code` as a minimal HTML page with `og:` tags that redirects into the app.

## Sources

- MDN: [`share_target`](https://developer.mozilla.org/en-US/docs/Web/Manifest/Reference/share_target), [Clipboard API](https://developer.mozilla.org/en-US/docs/Web/API/Clipboard_API)
- Chrome for Developers: [Web Share Target](https://developer.chrome.com/docs/capabilities/web-apis/web-share-target)
- caniuse: [share_target support](https://caniuse.com/mdn-manifests_webapp_share_target)
- web.dev: [Async Clipboard](https://web.dev/articles/async-clipboard)
- JetBrains: [Kotlin 2.5.0 released](https://blog.jetbrains.com/kotlin/2026/12/kotlin-2-5-0-released/)
