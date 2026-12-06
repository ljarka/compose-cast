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

Five community players were evaluated against all 13 demo `.rc` documents (RC `1.0.0-alpha25`):

1. **`yschimke/rc-players` (`v4.6.0`, `92a7cb8`, KMP/CMP + SwiftPM XCFramework + Wasm):**
   **13/13** demo screens load and render **pixel-faithfully** on Desktop JVM (`renderRcPng`, same
   CMP engine as iOS XCFramework and Wasm) — including embedded images/icons (`LAYOUT_IMAGE`),
   `ColorTheme`, `CoreText`, `Canvas` gauges/sparklines/SVG/gradients, `FitBox`, `CollapsibleRow`,
   `Flow`, `StateLayout`, and sliders. Public API (`RcComposePlayer`) supports `namedValues` (host
   variables), `onEvent` (host actions), `theme`, and `customComponents`. Actively released
   (`v4.6.0` on 2026-12-06) with a versioned SwiftPM `Package.swift` XCFramework and a browser Wasm
   bundle (`@yschimke/remote-compose-player-cmp`).
2. **`camaelon/remotecompose-experiments` (`84b4100`, C++/Skia `rc2image --theme light`):**
   **13/13** parse with zero errors; **9/13** render faithfully (including local `StateLayout` tap
   verified via `--events`); **4/13** (`main`, `layouts`, `components`, `collections`) miss only
   `LAYOUT_IMAGE` (op 234) painting (`LayoutOperations.cpp` has no `case 234:` in `paintComponent`).
3. **`jamesgoodwin/remotecompose-ios` (`016a7d7`, KMP + SwiftPM XCFramework):**
   Last updated 2026-09-09; **1/13** parses, **0/13** render (12/13 fail at byte 87 on opcode 97;
   `interactive` throws `IllegalStateException` on render).
4. **`deanalvero/remotecomposeplayer-cmp` (`da75737`, JVM target):**
   **0/13** parse — fails immediately on `COLOR_THEME` (op 196) and lacks `CoreText`,
   `HostNamedAction`, `DATA_BITMAP`/`LAYOUT_IMAGE`, `Flow`, `FitBox`, `CollapsibleRow`, and paths.
5. **`deanalvero/RemoteComposeUI` (`231fa0d`, SwiftUI):**
   Early prototype with 20 opcodes in `OperationRegistry.swift`.

## Recommendation

- **Short term:** keep [ADR 0022](../decisions/0022-android-only.md) (Android-only) until the
  Android SDK guide (T-061), mixed-apps bridge (T-068), and first real Android integration (T-065)
  land — don't split focus yet.
- **When iOS (or Web/Desktop) is wanted — YES, it is viable and worth a new ADR superseding 0022**,
  built on **`yschimke/rc-players` (`v4.6.0+`)**:
  - 13/13 pixel-faithful parity on our real `1.0.0-alpha25` demo suite today.
  - Ships a versioned **SwiftPM XCFramework** (iOS + macOS, no Kotlin toolchain needed in Swift apps)
    and a **KMP/CMP** library, plus a **Wasm** bundle (which could also replace or complement the
    Docker `preview-renderer` in `/admin` later).
  - **Verified on iOS Simulator (2026-12-06, Xcode 26.6, iPhone 17 Pro / iOS 26.5):** a minimal SwiftUI
    app linking the published `v4.6.0` `RcComposePlayer.xcframework` fetched live `.rc` documents
    from `server-app` over HTTP and rendered `main`, `dashboard`, `custom`, and `interactive`
    pixel-faithfully (`Debug` simulator `.app` bundle: 57 MB). Remaining to verify if we open an
    iOS ADR: `onEvent` navigation taps, live WebSocket data updates, and Release `ios-arm64` IPA
    size delta.
