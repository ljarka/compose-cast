# 0047 — A2UI only for the authoring chat in the Preview app; screens stay Remote Compose

- Status: Accepted (owner, 2026-12-12); scope widened by [0048](0048-agent-turns-as-a2ui-surfaces.md): whole agent turns, not only the controls
- Date: 2026-12-12
- Related: [0001](0001-remote-compose-wire-format.md), [0022](0022-android-only.md), [0036](0036-ai-screen-authoring.md), [0040](0040-developers-first-and-remote-compose-showcase.md), [0041](0041-experimental-ios-preview-via-rc-players.md), T-079

## Context

Google released A2UI (`androidx.a2ui`, alpha): an agent streams JSON that names components from a
catalog the app ships, and Compose renders them natively. The owner wants a chat in the Preview app
to create and publish screens from the phone (T-079). Options considered:

1. A2UI as a second screen format played by `sdk-android` — breaks ADR 0001, needs a catalog in
   every app, and the iOS preview (ADR 0041, RC players) could not show those screens.
2. A2UI as an input format on the server (A2UI → `ScreenDefinition` → RC) — safe but adds little:
   A2UI's streaming and agent loop are lost, and we already have DSL, JSON and AI authoring.
3. A2UI only for the **chat controls** (suggestions, undo, publish confirm); the generated screen is
   a draft played as Remote Compose.

## Decision

Option 3. A2UI is used only inside the optional `app-authoring` module that the Gradle plugin adds
to builds with `app.preview=true`. `sdk-android`, `app-shell` and branded apps never depend on A2UI.
Screens, drafts and previews always travel as Remote Compose documents. The server builds the A2UI
messages from a small fixed catalog; the model does not emit A2UI.

## Consequences

- ADR 0001 stays intact: one wire format for screens; the draft preview is exactly what gets published.
- The iOS preview keeps working for every screen.
- A2UI is alpha: API changes touch only `app-authoring`. A new A2UI fact goes to `docs/a2ui.md`
  (read the sources jar, never guess — same rule as Remote Compose).
- Branded APKs must contain no `androidx.a2ui` classes.

## How to verify it still holds

```bash
grep -rn "androidx.a2ui" --include=*.kts . | grep -v app-authoring   # empty
```
