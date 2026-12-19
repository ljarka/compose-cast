# 0055 — Gestures, haptics as host actions, and paint-only effects

- Status: Accepted
- Date: 2026-12-19

## Context

T-019 adds long-press and double-tap actions, haptic feedback, a ripple opt-out, and visual effects
(`alpha`, `rotation`, `scale`, `translate`, `offset`, `zIndex`) to `Modifier`. Verified in the RC
1.0.0-alpha25 sources and on the API 37 emulator (docs/remote-compose.md, behavior 37):

- `onLongClick` / `onDoubleClick` are `MultiClickModifier`s next to `onClick`. The View player
  detects them itself (`RemoteComposeView`, gesture detector on unless the document sets
  `FEATURE_CLICK_VERSION = 1`, which we never do). The first tap of a double tap runs the click.
- `RcScope.performHaptic` writes a `HapticFeedback` operation. It is not an `ActionOperation`, and a
  click modifier only runs action operations (`MultiClickModifier.performAction`), so a haptic
  cannot fire with a gesture from inside the document. The player adds its own fixed haptic per
  gesture (`hapticEffect(3)` = keyboard tap on click/double tap, `0` = none on long press).
- `offset` and the `graphicsLayer` translation are both paint-only; the layer is a `RenderNode`
  sized to the component that clips to its bounds, and expression-valued layer attributes and
  `zIndex` are read from the previous paint.

## Decision

1. `modifier.longPressAction` / `modifier.doubleTapAction` take the same `Action` as
   `modifier.action` (on-device toggles too) and are bound like it.
2. **Haptics travel as host actions.** `modifier.haptic` (`click`, `longPress`, `contextClick`,
   `confirm`, `reject`, `toggleOn`, `toggleOff`, `tick`, `dragStart`; each one of the player's
   `RcHaptic` kinds, mapped in `render/Haptics.kt`) adds `hostAction("haptic:<kind>")` before the
   action of every gesture of the component. `sdk-android` performs it with
   `View.performHapticFeedback` (same `HapticFeedbackConstants` table as the player's
   `HapticSupport`, with API-level fallbacks) and never delivers it to `onAction`. Unknown kinds
   from a newer server are ignored silently. `HapticCodec` (protocol) owns the wire name.
3. `modifier.ripple: false` turns off the touch-down ripple of all the component's gestures; there
   is one ripple per component however many gestures it has.
4. Effects are the outermost modifiers. `translate` and `offset` add up to one shift: an RC `offset`
   (dp, exact from the first frame) when there is no layer, otherwise the layer's translation in
   pixels (`density()` expression) so it is not clipped. Both keep layout and touch area in place.
   `zIndex` uses whole numbers (RC sorts by `(int) (a - b)`).

## Consequences

- Other players (community, web) that do not know `haptic:` host actions see an unknown host
  action and should ignore it; the gesture's own action still follows.
- Effects need Android 10 (API 29) on the View player: `AndroidPaintContext.startGraphicsLayer`
  uses `RenderNode` without a version check. Screens targeting API 26–28 should not use
  `alpha`/`rotation`/`scale`/`translate`.
- The Robolectric goldens paint the effects screen twice (`capture(repaint = true)`), like a device.
- Drag/swipe with continuous values stays in T-022; state-driven animation stays in T-017.
