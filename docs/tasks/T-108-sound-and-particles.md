# T-108 — `modifier.sound` and `modifier.particles`: a sound or confetti after a tap

Status: done · Roadmap: S8 (part of T-022, owner request) · Depends on: T-019 ·
Module: protocol, sdk-server, sdk-android, server-admin, server-app, compat-tests

## Goal

A component answers a tap with a short sound or with confetti, without code in the app.

## Design

```json
{ "type": "button", "label": "Pay", "action": { "type": "navigate", "screen": "thanks" },
  "modifier": { "sound": "success", "particles": "confetti" } }
```

Server: `render/Reactions.kt` (start values, canvas over the screen, confetti), `render/Sounds.kt` (tones → samples).
Decision and limits: [ADR 0073](../decisions/0073-sounds-and-particles-answer-a-gesture.md). What the player does:
[remote-compose.md](../remote-compose.md), behavior 44. Format: [screen-json-format.md](../screen-json-format.md).

## Done when

- A tap plays the sound once and throws confetti from the touched spot; the next tap does it again.
- The action still runs, the screen still scrolls, nothing is thrown with animations turned off.
- The demo screen `reactions` works on the real player, and its confetti in `/play`.

## Not done

- **Not yet tried on a phone**: built where no emulator runs. Nobody has heard the sounds yet. Check on the demo screen
  `reactions`: are they pleasant, is their volume right, is the confetti smooth.
- `/play` was checked for the confetti, not for the sound.
- An action that leaves the screen: the confetti goes with the screen, so use it where the user stays.
