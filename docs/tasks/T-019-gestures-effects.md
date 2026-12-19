# T-019 — Gestures and visual effects

Status: done · Roadmap: Etap 5 · Depends on: T-012 · Module: protocol, sdk-server, sdk-android

## Goal

More than one tap: long-press and double-tap actions, ripple feedback, haptics, and visual effects
(alpha, scale, rotation, translation, offset, z-order).

## Why

RC alpha23: `Modifier.onLongClick`, `onDoubleClick`, `onTouchDown/Up/Cancel`, `ripple()`,
`performHaptic(RcHaptic)`, `graphicsLayer { scaleX/Y, alpha, rotationZ, translationX/Y }`, `offset`,
`zIndex`, `drawWithContent` (`docs/remote-compose.md` → Procedural catalog).

## Design

- `modifier.longPressAction`, `modifier.doubleTapAction` (same `Action` type as `action`).
- Ripple: **done 2026-12-10** — `ripple()` on every click, always on (no model field yet; an opt-out
  `modifier.ripple: false` can come here). Misplaced on alpha25 (remote-compose.md behavior 27),
  owner accepted until alpha26.
- `modifier.haptic: "click" | "longPress" | …` (map to the `RcHaptic` constants that exist) fired
  with the action.
- `modifier.alpha`, `rotation` (deg), `scale`, `translate {x, y}` (dp), `offset {x, y}`, `zIndex`.

## Steps

Model → DSL → renderer → tests (`describe()` has `Ripple`, `GraphicsLayer`, `HostNamedAction`
under long-click) → demo `effects` (+ JSON) → screenshot → emulator: long-press and double-tap
reach the action router (`adb logcat -s ComposeCast`), haptic felt/logged.

## Acceptance criteria

- Long-press and double-tap dispatch distinct actions; tap still works on the same component.
- Ripple visible on buttons; effects render as in the golden.
- `./scripts/verify.sh` green.

## Docs to update

`docs/remote-compose.md` (gesture/ripple behavior on the View player), `protocol/AGENTS.md`,
`sdk-server/AGENTS.md`, README Etap 5, `docs/history.md`.

## Result (2026-12-19)

Done as designed, with three findings from the RC sources and the emulator (behavior 37,
[ADR 0055](../decisions/0055-gestures-haptics-and-effects.md)): haptics are `haptic:<kind>` host
actions (no `performHaptic` inside a click); `translate` and `offset` are both paint-only and add up
(an `offset` inside a `graphicsLayer` would be clipped); `zIndex` and layer expressions lag one
paint, so the goldens paint twice. Effects need Android 10+ (`RenderNode`).

## Out of scope

Drag/swipe gestures with continuous values (`addTouch` — T-022), animations tied to state (T-017).
