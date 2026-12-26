# 0073 — `modifier.sound` and `modifier.particles`: a sound or confetti after a tap

- Status: Accepted (2026-12-25; the owner picked the feature, the details were chosen while implementing)
- Date: 2026-12-25
- Builds on: [0055](0055-gestures-haptics-and-effects.md), [0053](0053-sdk-refreshes-the-player-clock-on-touch-down.md)

## Context

Remote Compose can play sounds and draw particle systems, but neither is an action: a tap can only set values. Its own
tone generator has one constant loudness at full volume. Details: [remote-compose.md, behavior 44](../remote-compose.md).

## Decision

1. **Two fields next to `haptic`**: `modifier.sound` (`click`, `pop`, `success`, `error`) and `modifier.particles`
   (`confetti`). They go with every gesture action of the component, also a button's own `action`.
2. **A small fixed set**, no own sound files and no particle settings. What a sound means stays the same in every app, and
   the document stays small. More kinds can be added without changing the format.
3. **The server makes the sounds** (`render/Sounds.kt`): 16-bit mono at 11 kHz, 1 to 9 KB each, in the document only when a
   component of the screen uses them, once.
4. **The tap writes the time, an impulse waits for it.** A canvas over the whole screen, only on screens that use one of
   the fields, plays the sound and draws the confetti from that time on. The document does it alone, without the app.
5. **Confetti is over after 1.6 seconds**, before the player would slow the drawing down, and it does not appear when
   animations are turned off in the system settings (`sdk-android` tells the document). The sound still plays.
6. **The sound is a sound of the interface** for Android: it follows the volume and the silent mode of the phone.

## Consequences

- A component without an action has no gesture, so the fields do nothing there, like `haptic`.
- Every screen that uses them has a canvas over its content. It takes no touches.
- An own sound file or other particles need a new decision.

## How to verify it still holds

`ReactionsTest` in `compat-tests` (the real player: tap, tap again, scroll under the canvas, animations off),
`ReactionsRenderTest`, `reactions.png`.
