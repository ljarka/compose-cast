# T-067 — Spike: compose-cast documents in community Remote Compose players (beyond Android)

Status: queued (after T-066) · Roadmap: S2 · Depends on: T-066 (the showcase documents) · Module: docs (+ a throwaway harness outside the build)

## Goal

Find out how far compose-cast's documents play outside the official Android player, and write the
result down. Time-box: **one agent session**. Showcase work only: Android stays the only supported
target ([ADR 0022](../decisions/0022-android-only.md), amended by
[ADR 0040](../decisions/0040-developers-first-and-remote-compose-showcase.md)).

## Why

The `.rc` format is not Android-only. Community players exist and were active in the week of
2026-12-06 (checked with `gh api`):

- [deanalvero/remotecomposeplayer-cmp](https://github.com/deanalvero/remotecomposeplayer-cmp) —
  Compose Multiplatform player: Android, iOS, Web, Desktop.
- [camaelon/remotecompose-experiments](https://github.com/camaelon/remotecompose-experiments) —
  C++/Skia (macOS/iOS/headless), Kotlin Multiplatform desktop, TypeScript (web/VS Code).

If our documents play there, that is a strong showcase point ("one server, several players") and
evidence for a future iOS decision; if not, the gaps are worth knowing.

## Design

- **No Xcode on the owner's Mac** (only Command Line Tools, 2026-12-06): test the **desktop/JVM**
  target of the CMP player (same common code as its iOS target) and the **headless C++/Skia**
  player; iOS simulator only if Xcode becomes available.
- Input: the documents of every demo screen, fetched from `/screens/{id}` (rendered for the player's
  supported document version: check what each player reads and use the server's capability
  negotiation, ADR 0021, to request a lower profile if needed).
- Output per player × screen: renders / renders with differences / fails (+ which RC operation),
  with a screenshot next to our golden.
- Read the players' sources for the operations they support; do not guess (rule 3).

## Acceptance criteria

- `docs/remote-compose.md` → "Community players" gets a compatibility table (player version/commit,
  date, per demo screen) and the unsupported operations.
- A recommendation in this file: is an iOS client worth a new ADR, and on which player.
- No new module, no dependency in the build, nothing published.

## Out of scope

An iOS SDK, app or shell; contributing fixes to the community players (may be suggested).
