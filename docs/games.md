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
| NYT Mini | nytimes.com/crosswords/game/mini | No (free) | Time-based | Varies | |
| NYT Crossword | nytimes.com/crosswords | **Yes** (NYT Games subscription) | Time-based | Varies | Full daily crossword. **VERIFY exact daily URL.** Needs a login, so open in a Custom Tab on Android (Google Sign-In is blocked in WebViews). |
| Globle | globle-game.com | No | Yes (copies daily result + stats) | Local midnight | |
| Worldle | worldle.teuteuf.fr | No | Yes (emoji grid) | Local midnight | Has its own Android/iOS apps too. |
| Krillion | krillion.io | No | **VERIFY** | **VERIFY** | Daily trivia launched July 2026, 7 prompts; rarer answers score more. Many clone sites exist, so use the official domain. |
| Noillirk | crowdict.com (?) | No | **VERIFY** | **VERIFY** | "Krillion backwards": common answers score more. Wikipedia says it is now **Crowdict**; several unofficial "Noillirk" sites exist. |
| Minemillion | minellion.io (?) | No | **VERIFY** | UTC (per a fan site) | **VERIFY name.** Probably *Minellion*, the Minecraft take on Krillion. |
| Cut the Shape | cutle.net (?) | No | Score shown (50/50 split) | 00:00 UTC (per one listing) | **VERIFY which site.** Probably *Cutle*; several sites use the name. |
| Poople | poople.io (?) | No | Yes (spoiler-free grid) | 08:00 UTC (per one write-up) | Daily word ladder ending in POOP. **VERIFY domain.** The spec says "Poople (neal.fun games)", but Poople is not a neal.fun game. Did we mean neal.fun games as a separate entry? |
| Minute Cryptic | minutecryptic.com | No | **VERIFY** | Midnight | One cryptic clue a day, with hints. |

## Open questions for the group

2. "Poople (neal.fun games)": is neal.fun meant to be a separate entry? Which neal.fun games (most aren't daily)?
3. Minemillion = Minellion?
4. Cut the Shape = Cutle? Which domain?
5. Krillion family: confirm official domains so we don't link to clone sites.

## Deferred

Not in v1. Kept here so the research isn't lost.

- **GeoGuessr** (geoguessr.com): skipped for v1 by the project owner. The free daily challenge (5 locations) **requires a GeoGuessr account**. Google Sign-In won't work inside the Android WebView; use a Custom Tab or email login. Completion signal would be `MANUAL` until verified. Score is on the results page.

## How the catalog is used

The backend owns this list (URL, completion signal, weight, reset rule) and serves it to clients. The Android app currently has a hardcoded copy in `FakeGameRepository` that mirrors this table.
