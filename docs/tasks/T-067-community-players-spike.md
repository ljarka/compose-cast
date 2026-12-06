# T-067 — Spike: compose-cast documents in community Remote Compose players (beyond Android)

Status: done (2026-12-06) · Roadmap: S2 · Depends on: T-066 (tested on all 13 existing demo screens at owner's request) · Module: docs (+ throwaway clones outside the repo)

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

## Results (2026-12-06)

Full per-screen table and verified opcode gaps are recorded in
[`docs/remote-compose.md` → Community players](../remote-compose.md#community-players).

- **`camaelon/remotecompose-experiments` (`84b4100`, C++/Skia `rc2image --theme light`):**
  **13/13** demo screens parse with zero errors, zero layout overflows, and zero unknown opcodes.
  **9/13** (`actions`, `adaptive`, `custom`, `dashboard`, `data`, `echo`, `interactive`, `live`,
  `onboarding`) render faithfully compared to our Android goldens — including `ColorTheme` (light
  and dark), `CoreText`, `Canvas` gauges/sparklines/SVG paths/gradients, `FitBox`,
  `CollapsibleRow`, `Flow`, `StateLayout` local tap toggle (`onboarding` verified with `--events`),
  and `HostNamedAction` callback support (`RemoteContext::hostNamedAction`).
  The remaining **4/13** (`main`, `layouts`, `components`, `collections`) render faithfully except
  that `LAYOUT_IMAGE` (op 234) reserves space and paints blank because `paintComponent` in
  `LayoutOperations.cpp` has no `case 234:` handler (`DATA_BITMAP` op 101 is already decoded in
  `SkiaPaintContext::loadBitmap`).
- **`deanalvero/remotecomposeplayer-cmp` (`da75737`, JVM target):**
  **0/13** demo screens parse. Every screen fails immediately on `COLOR_THEME` (op 196) and
  desynchronises the stream. Source inspection (`RcParserRegistry`, 65 ops) shows it also lacks
  `CoreText` (239), `HostNamedAction` (210) and any host-action callback, `DATA_BITMAP` (101) /
  `LAYOUT_IMAGE` (234), `ACCESSIBILITY_SEMANTICS` (251), `LAYOUT_FLOW`, `FitBox`, `CollapsibleRow`,
  and `PATH_DATA`/`DRAW_PATH`.

## Recommendation

**Keep ADR 0022 (Android-only) for now — do not open an iOS ADR yet**, for three reasons:
1. Neither community player is a published, versioned iOS SDK (`camaelon` is an experimental
   sandbox with a 150 MB pre-built Skia static library and no SwiftPM package, and `LAYOUT_IMAGE`
   still needs a paint handler in C++).
2. No Xcode on the owner's Mac, so an iOS target cannot be built or verified locally.
3. Our current priority (ADR 0040) is first real Android integration (T-061 → T-068 → T-065) and
   the RC showcase.

**When iOS does become a requirement:** build on **`camaelon/remotecompose-experiments` C++/Skia
(`rcX`)**, not `deanalvero/remotecomposeplayer-cmp`. `rcX` already plays 9/13 of our real
`1.0.0-alpha25` screens faithfully (including custom SVG/gradient components, dashboards, adaptive
layouts, and local state), already has an iOS Metal + SwiftUI viewer (`players/cpp/ios/`), and is
only **one small upstream PR** (`case 234:` `LayoutImage` painting in `LayoutOperations.cpp`) away
from 13/13 visual parity on our demo suite.
