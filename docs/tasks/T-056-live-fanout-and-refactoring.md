# T-056 — Live screen fan-out and refactoring of largest files

Status: done (2026-12-08) · Roadmap: quality · Depends on: — · Module: server-app, server-admin, app-shell

## Goal

Share live-screen polling across concurrent WebSocket clients watching the same screen, and split
the largest multi-responsibility files (`VisualPages.kt`, `ComposeCastActivity.kt`).

## Why

- `LiveRoute.kt` currently runs an independent polling loop per WebSocket connection; `N` clients
  watching the same live dashboard trigger `N` redundant upstream API calls and `N` renders.
- `VisualPages.kt` mixes routing, view-model mapping, and tree editing; `ComposeCastActivity.kt`
  mixes Activity lifecycle, navigation back stack, and UI.
- Main files over ~350 lines (2026-12-08): `server-admin` `VisualPages.kt` 673, `ComponentPages.kt`
  633, `ScreenAiPages.kt` 515, `PhonePreview.kt` 492, `ScreenPages.kt` 381, `FormRows.kt` 351;
  `app-shell` `ComposeCastActivity.kt` 387.

## Design

- Introduce a `LiveScreenHub` in `server-app` that maintains one shared producer coroutine per
  `(screenId, params, rcApiLevel, rcProfiles)` while at least one subscriber is connected,
  broadcasting frames via `SharedFlow` (and stopping when the last subscriber disconnects).
- Split `VisualPages.kt` into focused files (routes vs. form/tree view-model helpers).
- Extract back-stack and deep-link state logic from `ComposeCastActivity.kt` into a unit-testable
  state holder in `app-shell`.

## Steps (files to touch)

1. ~~`server-app/.../LiveRoute.kt` + `LiveScreenHub.kt` + unit test verifying fan-out (2 clients →
   1 upstream render per tick).~~ **Done** (2026-12-08): `LiveScreenHubTest`, route test in `LiveRouteTest`.
2. ~~`server-admin`: split every file in the list above into cohesive files (behaviour unchanged,
   `:server-admin:test` + `playwrightTest` green after each).~~ **Done** (2026-12-08, two commits): every `server-admin` main file ≤ 350 lines.
3. ~~`app-shell/.../ComposeCastActivity.kt`: extract navigation/back-stack state logic + unit tests.~~ **Done**
   (2026-12-08): the back stack already lives in `sdk-android` (T-060), so what was extracted is the
   shell's own logic — `ShellState.kt` (launch/link handling, reload-at-home, title, error text) with
   `ShellStateTest`; composables in `ComposeCastApp.kt`. Emulator: Maestro `smoke` + `live` green.

## Acceptance criteria

- Two concurrent WebSocket clients for the same live screen share a single render loop.
- No main source file in `server-admin` or `app-shell` exceeds ~350 lines.
- `./scripts/verify.sh` is green.

## Verification

`./scripts/verify.sh`

## Docs to update

`server-app/AGENTS.md`, `server-admin/AGENTS.md`, `app-shell/AGENTS.md`, `docs/history.md`.

## Out of scope

Multi-node pub/sub (Redis/NATS).
