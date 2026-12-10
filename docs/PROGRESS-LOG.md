# Progress Log

Shared log for everyone working on Bro vs Bro: humans **and** their agents. Read the latest entries before starting work; add one when you finish a session.

## Rules

- **Newest entry at the top**, directly under "Entries".
- One entry per work session, per person. Keep it short; link PRs/files instead of pasting them.
- Agents: write the entry on the human's behalf and name both (e.g. `Letsbecool + Claude`).
- Anything that needs someone else goes under **Needs** with an `@owner` tag (Kai, Mohikshit, Letsbecool) so it's greppable.
- Decisions also go into the root `CLAUDE.md` — this log records *when/why*, `CLAUDE.md` records *what is true now*.
- Don't rewrite other people's entries. Mark resolved items in your own new entry instead.

## Template

```md
### YYYY-MM-DD — <who> — <workstream>
**Done:** …
**Decisions:** … (also copied into CLAUDE.md)
**Needs:** @owner — …
**Next:** …
**Links:** PR #, files
```

## Entries

### 2026-12-10 — Letsbecool + Claude — Games list
**Done:** Applied the owner's games-list decisions across `CLAUDE.md`, `docs/games.md`, the web docs and `FakeGameRepository`.
**Decisions:** (also copied into CLAUDE.md)
- GeoGuessr deferred from v1 (moved to a Deferred section in `docs/games.md`; MANUAL signal and "I'm done" fallback code kept).
- No native iOS app. iPhone users use the web client; iOS Safari has no `share_target`, so "Paste result" is the primary capture method there.
- Crossword split into **NYT Mini** (free) and **NYT Crossword** (needs an NYT Games subscription).
- Minemillion is **Minellion** (minellion.io). Krillion's official site is krillion.io.
- Poople and neal.fun games are separate entries. neal.fun is not in `FakeGameRepository` until we know which games.
- Cut the Shape is kept but unidentified.
- Web stack decided: Vite + React + TypeScript PWA (`vite-plugin-pwa`), not Next.js; invite previews via a backend-served `/join/:code` page with `og:` tags.
**Needs:**
- @Mohikshit — what is Cut the Shape (site/game)?
- @all — which neal.fun games, if any?
**Next:** Verify share format and reset for Krillion, Noillirk, Minellion, Minute Cryptic; confirm the NYT Crossword daily URL.
**Links:** PR #1; `docs/games.md`

### 2026-12-10 — Letsbecool + Claude — Android / repo setup
**Done:** Set up the monorepo layout (`android/`, `backend/`, `web/`, `design/`, `docs/`). Scaffolded the Android app (Kotlin + Jetpack Compose, single-activity, placeholder screens, fake data, a game WebView that captures share-button results). Added CI that builds the Android app. Researched the web client and game-completion detection; wrote handouts for each workstream.
**Decisions:** Android stack = Kotlin + Jetpack Compose (owner-confirmed). Repo is a monorepo with one top-level folder per workstream.
**Needs:**
- @Kai — read `docs/handouts/backend.md`; confirm backend stack and the "share text as proof of completion" approach; own `POST /results`.
- @Mohikshit — read `docs/handouts/uiux.md`; design tokens + specs for the six placeholder screens.
- @all — the web client has no owner yet; see `docs/research/web-end.md`. Also confirm the game list ambiguities in `docs/games.md`.
**Next:** Wire Android to the real API once the contract exists; swap placeholder theme for design tokens.
**Links:** PR #1 (branch `setup/project-scaffold`)
