# Handout: Web client (owner needed)

Nobody owns the web client yet. Read [`docs/research/web-end.md`](../research/web-end.md) for the reasoning. This page is the short version for whoever picks it up.

## The approach in one paragraph

The web app **links out** to each game (new tab) instead of embedding it. When the player finishes, they tap the game's Share button and then **"Paste result"** in Bro vs Bro. Installed-PWA users on Android Chrome can share straight into the app via `share_target`. The text goes to the same `POST /results` endpoint Android uses, and the backend parses and scores it.

## Proposed stack

Next.js (App Router) + TypeScript, deployed on Vercel, installable as a PWA. API types generated from `backend/api/openapi.yaml`. Styling from `design/tokens/` as CSS variables.

## Milestones

1. **Skeleton:** `web/` Next.js app, sign-in, Today list (links out), Paste result → `POST /results`, chat-unlocked state.
2. **PWA:** manifest, service worker, `share_target` → `/share` route; "Add to Home screen" nudge on Android.
3. **Social:** groups (create/join via invite link), leaderboards, chat (realtime transport per Kai).
4. **Invite previews:** server-rendered `og:` tags on `/join/<code>`.

## Dependencies

- Kai: API contract + auth flow.
- Mohikshit: tokens + screen specs (the same specs as Android, adapted to desktop widths).

When someone takes this on: put your name in `CLAUDE.md`'s workstream table and add a `PROGRESS-LOG` entry.
