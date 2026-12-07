# T-073 — Unified pointer input globally (fixes sibling scroll cross-propagation)

Status: done (PoC complete; global flag reverted per owner fallback) · Roadmap: quality (owner decision 2026-12-07: "flaga globalnie, najwyżej wycofamy") · Depends on: T-014 · Module: sdk-server, compat-tests, docs

## Goal

Enable `FEATURE_UNIFIED_POINTER_INPUT` in every document the renderer produces, so the RC player
uses the hit-path pointer router (`ScrollModifierOperation2`, `ClickModifierOperation2`, …) instead
of the legacy force-walk dispatch. Fixes behavior 23 (dragging one carousel scrolls sibling
carousels; owner's `allegro2`) on alpha25 without waiting for alpha26.

## Why

- Behavior 23 verified alpha23/24/25: legacy `touchDrag` force-walks every registered scrollable
  without hit tests (`docs/remote-compose.md`).
- Upstream Pointer Input Refactor (bug 567170463) ships in alpha25 behind the header flag
  (default off); the same opcodes rebind to the `*2` readers
  (`Operations.createMapWithNewPointerInputOperations`), so a header HTag opts existing documents
  in. Commit `a1965f5def2`: child that took the move wins; scroll takes moves only after slop,
  along its axis.
- Owner: enable globally, revert if it misbehaves. The flag swaps **all** pointer ops (click,
  multi-click, ripple, touch expression) — PoC must cover clicks, slider, carousels, live.

## Steps

1. PoC before enabling: scratch data dir (examples/demo copy + a two-carousel `carousels` screen),
   demo server on 8081, sdk-sample (`-PsampleServerUrl`), emulator + Maestro: horizontal swipe on
   the top carousel leaves the bottom one in place; bottom swipe scrolls it; clicks/actions and
   the slider still work.
2. `RemoteComposeRenderer`: add `HTag(Header.FEATURE_UNIFIED_POINTER_INPUT, 1)` to the buffer tags.
3. Regression: compat-tests Robolectric test — two horizontal carousels in a vertical scroll,
   horizontal drag on the top one, post-drag golden (bottom unchanged); look at the PNG.
4. Existing goldens + Maestro smoke/layouts/live on the emulator with the flag on; re-record only
   after looking at diffs (rule 4).
5. Docs: behavior 23 note (enabled globally, revert path), upgrade playbook (flag swaps pointer
   ops — re-verify on RC upgrade), ADR recording the owner decision.

## Acceptance criteria

- Emulator: cross-scroll gone; slider, clicks, live screens behave as before.
- `./scripts/verify.sh` green; new regression test + golden looked at.
- Revert = drop the HTag (one line); documented.

## Out of scope

Per-screen flag opt-in (global per owner); upstream bug follow-up (567170463).

## Result (2026-12-07)

- Flag enabled globally in `HEADER_TAGS`, PoC run, then **reverted** (one line) per the owner's
  fallback: alpha25's v2 pointer path repaints touch-bound merged text late (gauge label `100`
  vs `100%` after drag; legacy immediate — pixel-dump proof) and horizontal scroll did not engage
  under a Robolectric swipe at all. Static goldens unchanged (pixelDifferences=0); all other
  compat tests green with the flag on except the slider live-update pixel assertion.
- Emulator PoC of the cross-scroll fix not completed: the AVD crashed (SIGABRT) and the restart
  never reached adb; evidence gathered under Robolectric instead.
- Knowledge recorded in `docs/remote-compose.md` behavior 23 (upstream refactor, opt-in mechanism,
  PoC outcome). Retry on alpha26+ / upstream maturity; v2 issues are upstream-report candidates.
- `allegro2` cross-scroll remains a documented RC limitation (behavior 23); screen-level options:
  redesign one carousel (grid/Flow or paging via actions + visibility).
