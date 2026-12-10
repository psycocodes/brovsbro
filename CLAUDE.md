# Bro vs Bro

Local + global leaderboard for daily games. Friend groups play the same daily games, compete locally, and groups themselves compete globally as clans.

## v1 scope

- Browser games only; mobile version included in v1.
- Stack is not decided yet. Do not scaffold code until each workstream owner confirms their part.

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

Krillion, Minemillion, Noillirk, Geoguessr, Cut the Shape, Wordle, Crossword, Connections, Poople (neal.fun games), Globle, Minute Cryptic, Worldle.

Open question for Backend: how "done playing" is detected per game (many are third-party), since chat unlock and scoring depend on it.

## Workstreams

| Workstream | Owner | Scope |
|---|---|---|
| UI/UX and Animations | Mohikshit | Design system, screens, motion, mobile-first layouts, leaderboard/streak/chat visuals |
| Android dev | Letsbecool | Android app for v1: game embedding, group/leaderboard screens, chat, notifications |
| Backend and Auth | Kai | Email auth, users, groups, clans, scoring and streak engine, leaderboards, chat service, game-completion detection |

### Boundaries

- Backend owns the API contract. Android and UI/UX consume it; propose changes to Kai rather than working around them.
- UI/UX hands designs/specs to Android; Android does not invent visual patterns.
- Scoring weights, group bonus rules, and streak rules live in backend config, not hardcoded in clients.

## Working agreements

- Read the latest entries in `docs/PROGRESS-LOG.md` before starting; add an entry (newest at top) when you finish a session. Agents do this too.
- Keep changes inside your workstream's area unless coordinated with the owner.
- Update this file when a decision (stack, API shape, scoring rule) is made.
- Small, focused commits; do not commit secrets.
