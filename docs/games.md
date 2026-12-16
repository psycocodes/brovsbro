# Games catalog (v1 pool)

Research snapshot: 2026-12-10. **VERIFY** = couldn't confirm the canonical site or behaviour from public sources; someone should open it on a phone and check.

Columns:
- **Account**: does the daily need a login on the game's own site?
- **Share**: does the game produce share text (our proof of completion)?
- **Reset**: when "today's" puzzle rolls over (matters for streaks and "today" on the backend).

| Game | Best-known URL | Account | Share | Reset | Notes |
|---|---|---|---|---|---|
| Wordle | nytimes.com/games/wordle | No | Yes (emoji grid, `Wordle N X/6`) | Local midnight | Share copies to clipboard on most browsers. |
| Connections | nytimes.com/games/connections | No | Yes (emoji grid) | Local midnight | |
| NYT Mini | nytimes.com/crosswords/game/mini | **Yes** (asked to subscribe, 2026-12-16) | Time-based | Varies | |
| NYT Crossword | nytimes.com/crosswords | **Yes** (NYT Games subscription) | Time-based | Varies | Full daily crossword. **VERIFY exact daily URL.** Needs a login, so open in a Custom Tab on Android (Google Sign-In is blocked in WebViews). |
| Globle | globle-game.com | No | Yes (copies daily result + stats) | Local midnight | |
| Worldle | worldle.teuteuf.fr | No | Yes (emoji grid) | Local midnight | Has its own Android/iOS apps too. |
| Krillion | krillion.io | No | Yes: `Krillion #154 🦐`, score, one emoji per prompt | **VERIFY** | Daily trivia launched July 2026, 7 prompts; rarer answers score more. Official site is krillion.io. Its own tiers: 0-150, 151-250, 251-350, 351-449, 450+ (top). |
| Noillirk | crowdict.com | No | **VERIFY** | **VERIFY** | "Krillion backwards": common answers score more. The site calls itself "Crowdict, formerly Noillirk": 10 questions, 2,500 is perfect. |
| Minellion | minellion.io | No | **VERIFY** | 00:00 UTC (per its About page) | The Minecraft take on Krillion, 7 prompts. |
| Cut the Shape | cutle.net (?) | No | Score shown (50/50 split) | 00:00 UTC (per one listing) | **Unknown which game/site; cutle.net is only a guess.** On 2026-12-16 cutle.net's "latest" puzzle was still Sep 28, so it may be abandoned. Several sites use the name. |
| Poople | poople.io (?) | No | Yes (spoiler-free grid) | 08:00 UTC (per one write-up) | Daily word ladder ending in POOP. **VERIFY domain.** |
| neal.fun games | neal.fun | No | Mostly no | n/a | Which specific games, and how completion is detected, is open: most neal.fun games aren't daily or shareable. Open question for the group. |
| Minute Cryptic | minutecryptic.com | No | **VERIFY** | Midnight | One cryptic clue a day, with hints. |

## Open questions for the group

1. @Mohikshit: which game/site is Cut the Shape?
2. neal.fun games: which specific games, if any, and how do we detect completion (most aren't daily or shareable)?

## Deferred

Not in v1. Kept here so the research isn't lost.

- **GeoGuessr** (geoguessr.com): skipped for v1 by the project owner. The free daily challenge (5 locations) **requires a GeoGuessr account**. Google Sign-In won't work inside the Android WebView; use a Custom Tab or email login. Completion signal would be `MANUAL` until verified. Score is on the results page.

## How the catalog is used

The backend owns this list (URL, completion signal, weight, reset rule) and serves it to clients. The Android app currently has a hardcoded copy in `FakeGameRepository` that mirrors this table.
