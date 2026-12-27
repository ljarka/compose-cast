# T-109 — `include`: one screen as a part of others

Status: done · Roadmap: S8 (part of T-022, owner request) · Depends on: T-006 ·
Module: protocol, sdk-server, server-admin, server-app, compat-tests

## Goal

A part that many screens share (footer, help box, product card) is written once and changed in one place.

## Design

```json
{ "type": "include", "screen": "product", "params": { "id": "{{item.id}}" } }
```

`sdk-server`: `Includes.kt` (checks, putting together), `Binder.kt` (`BoundScreen` binds the includes last),
`ScreenRegistry.kt` (`includable` for previews). Decision and limits:
[ADR 0074](../decisions/0074-include-a-screen-in-other-screens.md). Format: [screen-json-format.md](../screen-json-format.md).

## Done when

- An included screen shows with its own params and data, also in a `repeat` and in another included screen.
- Wrong includes are refused before anything is served; removing an included screen is refused.
- The demo screen `include` renders on the real player.

## Not done

- The panel: choosing the screen from a list (now its id is typed), params as fields (now JSON), and "included in" on a
  screen's page.
- Nested Remote Compose documents and macros, which could make documents smaller: T-022.
