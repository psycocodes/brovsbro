# Bro vs Bro

Local + global leaderboard for daily games. Friend groups play the same daily games, compete locally, and groups themselves compete globally as clans.

## v1 scope

- Browser games only; mobile version included in v1.
- No native iOS app. iPhone users play via the web client (browser). iOS Safari doesn't support PWA `share_target`, so the "Paste result" flow is the primary capture method on iPhone.
- Do not scaffold code for a workstream until its owner confirms the stack (see Decisions).

## Decisions

| Area | Decision | Status |
|---|---|---|
| Repo layout | Monorepo: `android/`, `backend/`, `web/`, `design/`, `docs/` | Decided 2026-12-10 |
| Android | Kotlin + Jetpack Compose, single activity; scaffolded in `android/` | Decided 2026-12-10 (Letsbecool) |
| Backend | TypeScript + Fastify + Postgres (Drizzle), PGlite for dev/tests; contract in `backend/api/openapi.yaml` | Merged 2026-12-16 with Kai's OK (PR #2); scoring/bonus/streak rules still open, see `backend/README.md` |
| Sign-in | Google sign-in is the main method; email codes stay as a fallback for development | Requested by Letsbecool 2026-12-16; Kai to review the endpoint (`POST /auth/google`) |
| Web | Vite + React + TypeScript PWA, games linked out (not embedded) | Decided 2026-12-10 (stack); still needs an owner; see `docs/research/web-end.md` |
| Completion detection | Proposal: game share text is the proof; clients capture it, backend parses/scores per game | Proposal; Kai to confirm (`docs/handouts/backend.md`) |

## Where things are

- `docs/PROGRESS-LOG.md`: shared session log (humans + agents)
- `docs/games.md`: per-game URLs, account needs, share formats, open questions
- `docs/research/`: investigations; `docs/handouts/`: per-workstream briefs
- `android/README.md`: Android toolchain, code map, conventions; `android/V1-CHECKLIST.md`: what's left for v1
- `backend/README.md`: how to run the backend, its rules, open questions for Kai; `backend/api/openapi.yaml`: the API contract

## Features

- **Auth:** lowest friction possible. The email a user signs in with is the single identity across all games.
- **Scoring:** set by the dev per game. Each game has its own weight (how much it carries toward totals).
- **Local groups:** small friend groups (like YPT). The group creator chooses which games the group plays.
- **Global leaderboard:** individual players ranked across all games.
- **Clans:** a group can appear on the global board as a clan, showing how good a friend group is.
- **Streaks:** consecutive-day play streaks.
- **Group bonus:** more points when most of a group plays at once.
- **Post-game chat:** unlocks only after the system detects the user has finished the game. Exists at both group (local) and global level.

## Games (v1 pool)

Krillion, Minellion, Noillirk, Cut the Shape, Wordle, NYT Mini, NYT Crossword, Connections, Poople, neal.fun games, Globle, Minute Cryptic, Worldle.

Details and open questions (what Cut the Shape is, which neal.fun games): `docs/games.md`.

Open question for Backend: how "done playing" is detected per game (many are third-party), since chat unlock and scoring depend on it. A proposal is in `docs/handouts/backend.md`.

## Workstreams

| Workstream | Owner | Scope |
|---|---|---|
| UI/UX and Animations | Mohikshit | Design system, screens, motion, mobile-first layouts, leaderboard/streak/chat visuals |
| Android dev | Letsbecool | Android app for v1: game embedding, group/leaderboard screens, chat, notifications |
| Backend and Auth | Kai | Email auth, users, groups, clans, scoring and streak engine, leaderboards, chat service, game-completion detection |
| Web client | _unassigned_ | Browser version; see `docs/handouts/web.md` |

### Boundaries

- Backend owns the API contract. Android and UI/UX consume it; propose changes to Kai rather than working around them.
- UI/UX hands designs/specs to Android; Android does not invent visual patterns.
- Scoring weights, group bonus rules, and streak rules live in backend config, not hardcoded in clients.

## Working agreements

- Read the latest entries in `docs/PROGRESS-LOG.md` before starting; add an entry (newest at top) when you finish a session. Agents do this too.
- Keep changes inside your workstream's area unless coordinated with the owner.
- Update this file when a decision (stack, API shape, scoring rule) is made.
- Small, focused commits; do not commit secrets.
- **Merge PRs with "Rebase and merge" only.** Never use a normal merge commit (or squash). Keep `main` linear: rebase your branch onto `main` before merging (`git fetch origin && git rebase origin/main`); don't merge `main` into your branch.
