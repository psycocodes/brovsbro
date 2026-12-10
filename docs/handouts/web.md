# Handout: Web client (owner needed)

Nobody owns the web client yet. Read [`docs/research/web-end.md`](../research/web-end.md) for the reasoning. This page is the short version for whoever picks it up.

## The approach in one paragraph

The web app **links out** to each game (new tab) instead of embedding it. When the player finishes, they tap the game's Share button and then **"Paste result"** in Bro vs Bro. Installed-PWA users on Android Chrome can share straight into the app via `share_target`. The text goes to the same `POST /results` endpoint Android uses, and the backend parses and scores it.

**iOS:** there is no native iOS app in v1, so this web client is the iPhone path. iOS Safari doesn't support PWA `share_target`, so "Paste result" is the primary capture method on iPhone. Design and test it mobile-Safari-first.

## Stack

Vite + React + TypeScript (decided 2026-12-10), installable as a PWA via `vite-plugin-pwa`; static hosting. API types generated from `backend/api/openapi.yaml`. Styling from `design/tokens/` as CSS variables.

## Milestones

1. **Skeleton:** `web/` Vite + React + TS app, sign-in, Today list (links out), Paste result → `POST /results`, chat-unlocked state.
2. **PWA:** manifest, service worker, `share_target` → `/share` route; "Add to Home screen" nudge on Android.
3. **Social:** groups (create/join via invite link), leaderboards, chat (realtime transport per Kai).
4. **Invite previews:** the backend serves `GET /join/:code` as a minimal HTML page with `og:` tags that redirects into the app (backend work, see `backend.md`).

## Dependencies

- Kai: API contract + auth flow.
- Mohikshit: tokens + screen specs (the same specs as Android, adapted to desktop widths).

When someone takes this on: put your name in `CLAUDE.md`'s workstream table and add a `PROGRESS-LOG` entry.
