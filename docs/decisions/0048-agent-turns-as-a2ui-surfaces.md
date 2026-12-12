# 0048 — Agent turns as A2UI surfaces with a compose-cast chat catalog (`ScreenPreview`)

- Status: Accepted (owner, 2026-12-12)
- Date: 2026-12-12
- Amends: [0047](0047-a2ui-only-for-the-authoring-chat.md) (scope: "only the chat controls" → whole agent turns)
- Related: [0001](0001-remote-compose-wire-format.md), [0036](0036-ai-screen-authoring.md), T-079

## Context

ADR 0047 limited A2UI to the chat's controls (suggestion buttons, Undo, Publish). On the emulator
the owner asked for more (2026-12-12): "we are supposed to use A2UI here", a chat laid out like
opencode, and every agent message showing **its own** version of the screen in the history —
"not screenshots". With A2UI only on the buttons, the text and the preview were plain Compose in
the app, and there was a single preview of the current draft.

## Decision

Every agent turn is **one A2UI surface** (`turn-<id>`) built by the server (`ChatA2ui`): its text,
problems, an "Undone" note, a **`ScreenPreview`** component, suggestions and the Undo/Publish card.
The surfaces use a compose-cast catalog, `urn:composecast:a2ui:chat:v1` = the A2UI basic catalog
plus `ScreenPreview` (property `turn`). The app builds it with `A2uiCatalog(...)` from the Material
basic catalog's components and functions plus its own `A2uiComponent`, which plays that turn's
screen as a **Remote Compose document** (`GET /admin/api/mobile/screens/{id}/turns/{turn}/document`,
the turn's saved screen JSON rendered like for an app). The app draws only the user's messages,
publish notes, the message field and the top bar natively.

Unchanged from 0047: screens never travel as A2UI (`ScreenPreview` only says where the RC document
goes), A2UI lives only in `app-authoring` (Preview app), the model never emits A2UI.

## Consequences

- The history shows each version of the screen, played natively (live data, interactive), never images.
- Each agent turn stores its screen JSON (`screen_chat_turns.screen_json`, schema v5); the server
  renders a turn's document on request (no cache yet: fine for a chat; add one if it shows up).
- The catalog id is ours, so a generic A2UI client cannot render these surfaces; only the Preview app
  is meant to (A2UI matches catalogs by plain string equality, `docs/a2ui.md`).

## How to verify it still holds

```bash
./gradlew :server-admin:test --tests '*MobileApiTest*'   # surfaces with ScreenPreview, turn documents
maestro test -e SERVER=… -e EMAIL=… -e PASSWORD=… -e SCREEN=… -e REPLY=… -e DARKER=… app-preview/maestro/authoring.yaml
```
