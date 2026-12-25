# 0072 — `modifier.tilt`: components that follow the tilt of the phone

- Status: Accepted (2026-12-25; the owner picked the feature, the details were chosen while implementing)
- Date: 2026-12-25
- Builds on: [0055](0055-gestures-haptics-and-effects.md), [0053](0053-sdk-refreshes-the-player-clock-on-touch-down.md)

## Context

Remote Compose documents can read the accelerometer. The Android player (alpha26) reads it only 5 times a second and does
not redraw when a value arrives, so a document alone shows a still picture or jerks. Details:
[remote-compose.md, behavior 43](../remote-compose.md).

## Decision

1. **An effect, not a component**: `modifier.tilt {shift, turn}`. `shift` (dp) moves a component towards the lower edge
   of the phone; several components with different shifts look like layers at different depths. `turn` (degrees)
   turns it like a card in the hand. Painted only, like the other effects.
2. **Zero is the usual way of holding a phone** (about 40 degrees from the table), and the movement slows down towards
   its limit instead of stopping. Without a sensor nothing moves.
3. **`sdk-android` feeds the sensor**: 50 readings a second, smoothed, turned with the screen, only while the view is on
   screen and its document uses the accelerometer. The document stays standard Remote Compose. With animations turned
   off in the system settings nothing moves.
4. **One layer at a time.** `alpha`, `rotation`, `scale` and `tilt.turn` inside a component that already has one of them
   are refused, because the player shows an error instead of the whole screen. This was so before `tilt`, but nothing
   warned about it. `tilt.shift` needs no layer.

## Consequences

- A stored screen with one such effect inside another no longer validates. It did not work on a phone before either.
- A component with a gradient and an effect that needs a layer gets a box around it; before, its gradient did not fade,
  turn or scale with the rest.
- In `/play` and the panel's preview tilted components stand in their place.
- The screen is redrawn at least 5 times a second while a tilted component is shown, up to 50 while the phone moves.
- `tilt.turn` needs Android 10, like the other layer effects.

## How to verify it still holds

`TiltTest` in `compat-tests` (the real player with a simulated accelerometer), `TiltRenderTest`, `tilt.png`,
`tilt-moved.png`. After an RC upgrade check in the player's sources whether sensor values redraw and layers nest.
