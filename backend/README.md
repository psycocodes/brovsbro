# backend/

**Owner:** Kai (Backend and Auth)

Email auth, users, groups, clans, scoring and streak engine, leaderboards, chat service, game-completion detection, and the API contract that Android and web consume.

Stack: **not decided** — Kai to confirm, then record the decision in the root `CLAUDE.md`.

Start here: [`docs/handouts/backend.md`](../docs/handouts/backend.md) lists what the clients need from the API and a proposed approach to completion detection.

The API contract should live in this folder (e.g. `backend/api/openapi.yaml`) so both clients can generate typed clients from it.
