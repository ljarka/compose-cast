# T-107 — `modifier.tilt`: components that follow the tilt of the phone

Status: done · Roadmap: S8 (part of T-022, owner request) · Depends on: T-019 ·
Module: protocol, sdk-server, sdk-android, server-admin, server-app, compat-tests

## Goal

A background or a card moves when the user tilts the phone (parallax).

## Design

```json
{ "type": "box", "modifier": { "tilt": { "shift": 20 } }, "children": [] }
{ "type": "card", "modifier": { "tilt": { "turn": 15 } }, "children": [] }
```

Server: `render/TiltValues.kt` (sensor → -1..1), `render/Effects.kt`. App: `TiltSensor.kt`. Decision and limits:
[ADR 0072](../decisions/0072-tilt-follows-the-phone.md). What the player does: [remote-compose.md](../remote-compose.md),
behavior 43. Format: [screen-json-format.md](../screen-json-format.md).

## Done when

- Components move towards the lower edge and come back; a card with a gradient turns as a whole.
- The sensor runs only for screens that use it, and nothing moves with animations turned off.
- The demo screen `tilt` works on the real player and opens in `/play` (still there).

## Not done

- **Not yet tried on a phone**: built where no emulator runs, tested with the real player and a simulated sensor. Check
  on the demo screen `tilt`: is the movement smooth, is the direction natural, does it work in landscape.
- Compass, gyroscope and light sensor: no screen needs them yet.
