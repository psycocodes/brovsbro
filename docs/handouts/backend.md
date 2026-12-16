# Handout: Backend and Auth (Kai)

> **Status 2026-12-11:** this handout has been implemented in `backend/` (merged in PR #2) with Kai's go-ahead (TypeScript + Fastify + Postgres). The contract now lives in `backend/api/openapi.yaml`; open questions for Kai are in `backend/README.md`. This file is kept for history.

From: Android (Letsbecool). What the clients need from you, and a proposal for the open "how do we detect done?" question. **You own the contract.** Treat everything below as a request, not a spec. Push back freely.

## 1. Proposal: share text is the proof of completion

Nearly every game in the pool ends with a Share button that produces text (e.g. `Wordle 1,234 3/6` + emoji grid). Clients capture that text and send it raw. **You parse and score it server-side.**

- Android captures it automatically (hooking `navigator.share`/clipboard inside the game WebView). This already works in the scaffold.
- Web captures it by paste or a PWA share target (`docs/research/web-end.md`).
- Games with no share output send `source: MANUAL` ("I'm done" button).

What this asks of you:
- One **parser per game**: extract puzzle id/number or date, plus the score (guesses, time, points, %).
- **Validate:** right game, today's puzzle (see day boundaries below), not already submitted (idempotent per user + game + puzzle).
- **Unparseable text:** store it raw and flag it. Your call whether it still unlocks chat.
- Scoring weights, group bonus and streak rules stay in backend config (`CLAUDE.md`).

## 2. Endpoints the clients need (proposed shapes)

```
Auth (email = identity, lowest friction: magic link or OTP — your choice)
  POST /auth/start            { email }                      -> 204
  POST /auth/verify           { email, code }                -> { token, user }
  GET  /me                                                   -> { id, email, displayName, streakDays, totalPoints }

Games
  GET  /games                 -> [{ id, name, url, requiresAccount, completion: "SHARE_TEXT"|"MANUAL", resetRule }]
  # weights stay server-side; clients don't need them

Groups / clans
  POST /groups                { name, gameIds }              -> Group      (creator picks games)
  POST /groups/join           { inviteCode }                 -> Group
  GET  /groups                                               -> [GroupSummary]
  GET  /groups/{id}/today     -> [{ gameId, done, membersDone, membersTotal }]   # drives the group-bonus UI
  PATCH /groups/{id}          { isClan?, gameIds? }

Results (the important one)
  POST /results               { gameId, text, source: "WEB_SHARE"|"CLIPBOARD"|"MANUAL"|"PASTE", capturedAt }
                              -> { accepted, puzzleId, score, chatUnlocked, reason? }
  GET  /results/today         -> [{ gameId, score }]

Leaderboards
  GET  /leaderboards/players?period=day|week|all
  GET  /leaderboards/clans?period=...
  GET  /groups/{id}/leaderboard?period=...

Chat (unlocked per game per day after a result is accepted)
  GET  /chat/{gameId}/{scope: group|global}?groupId=&before=
  POST /chat/{gameId}/{scope}  { text }
  realtime: WebSocket / SSE / hosted service — your choice, just document it

Push (later)
  POST /devices               { fcmToken }
```

Matching client code: `android/app/src/main/java/com/brovsbro/app/data/` (models + repository interfaces). When your contract lands, we rename to match it.

## 3. Things to decide

- [ ] Backend stack (record it in `CLAUDE.md`).
- [ ] Put the contract in `backend/api/openapi.yaml` so Android and web can generate typed clients.
- [ ] **Day boundaries per game:** several reset at the player's local midnight; others at a fixed UTC time (see `docs/games.md`). "Today", streaks and the group bonus depend on this. Suggestion: clients send their timezone; each game in config has `resetRule: LOCAL_MIDNIGHT | UTC_AT(HH:MM)`.
- [ ] Group bonus definition: what counts as "most of a group plays at once" (same day? within N hours?).
- [ ] Auth method: magic link vs 6-digit OTP. OTP is smoother on mobile, because no app switch is needed.
- [ ] Cheat tolerance: friend-group trust is probably fine for v1; reject wrong puzzle ids and duplicates.
- [ ] Invite previews: serve `GET /join/:code` as a minimal HTML page with `og:` tags (for link previews in WhatsApp etc.) that redirects into the web app / Android app. The web client is a static Vite app, so previews come from the backend.

## 4. Things Android will send you

- Raw share text up to 4,000 chars, trimmed. One tap that fires several hooks is deduped on device.
- `capturedAt` in epoch millis (device clock; don't trust it for ordering).
