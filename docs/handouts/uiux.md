# Handout: UI/UX and Animations (Mohikshit)

From: Android (Letsbecool). The Android app runs end-to-end with **placeholder** visuals (Material defaults + a temporary palette). Every screen below exists and is waiting for your design. Android won't invent visual patterns (`CLAUDE.md`), so anything not specced stays placeholder.

## Screens that exist now (placeholders)

| Screen | What it does today | What we need from you |
|---|---|---|
| Sign in | Email field + Continue | Layout, brand moment, error/loading states; the OTP/magic-link step once Kai picks one |
| Today | List of the group's games, done ✓ state, Chat shortcut when done | Game cards (icon/art per game?), done vs not-done, group progress ("4/6 played"), streak display |
| Game | Full-screen game WebView + "Result captured · chat unlocked" banner | The capture moment is the key celebration: banner/animation spec. Plus the top bar over a third-party page |
| Chat | Locked state; Group/Global toggle; message list + input | Locked state visual, message bubbles, spoiler-friendly look, group vs global distinction |
| Groups | List of my groups, member count, Clan badge | Group card, create/join flow (invite code/link), group detail with members + today's progress |
| Leaderboard | Players / Clans tabs, rank, points, streak | Rank rows, top-3 treatment, "you" highlight, streak flame, period switch (day/week/all) |

Bottom navigation: **Today · Groups · Leaderboard**. Change it if you want.

## Screens not built yet (need design first)

- Onboarding (what the app is, pick or join a group)
- Profile (streak calendar, per-game stats)
- Group create/join, group settings (creator picks games, clan toggle)
- Notifications / reminders ("your group is 4/6 done")
- Empty, error and loading states everywhere

## Handoff format that makes Android (and web) fastest

1. **Tokens as JSON** in `design/tokens/`: colors (light + dark), type scale (font family, size, line height, weight), spacing, corner radii, elevation, and motion (durations + easing curves). These map 1:1 to `android/.../ui/theme/` and to CSS variables on web.
2. **One spec per screen** in `design/screens/<screen>.md`: Figma frame link, states (empty, loading, error, done), and any interaction notes.
3. **Motion:** durations + easing in tokens. Complex animations as Lottie JSON in `design/motion/`.
4. **Assets:** SVG preferred (Android converts them to vector drawables). App icon: an adaptive icon (foreground + background layers, 108dp canvas with a 66dp safe zone).
5. **Fonts:** name + license. If it's a Google Font, say so; we can load it as a downloadable font.

## Constraints worth knowing

- Mobile-first, edge-to-edge (content draws behind the status and nav bars).
- Dark mode supported from day one. Wallpaper-based dynamic color is **off** so the brand stays consistent.
- The game screen is a third-party page. We control only the top bar and anything we overlay. Keep overlays small so the game stays playable.
