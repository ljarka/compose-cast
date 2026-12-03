# 0036 — AI screen authoring preserves server-owned configuration

- Status: Accepted (owner, 2026-12-01)
- Date: 2026-12-01
- Related: [0015](0015-screen-model-is-the-product.md), [0028](0028-visual-editor-htmx-server-state.md), T-062

## Context

The admin already supports AI-authored custom components. Screen-level assistance should also
create a complete component tree and layout, without bypassing the visual editor's validation or
exposing the credentials held by screen data sources. A user confirmed that AI may change the
screen title and components but must preserve its id, data sources and other configuration.

## Decision

- Reuse the configured Ollama/OpenAI-compatible client and chat history from component AI.
- The screen prompt contains the current title and component tree, brand colors, names (not
  definitions) of existing data sources, parameters and values, and the ids, descriptions and
  parameter specs of existing custom components so the model reuses them when suitable. Data-source
  URLs, headers and credentials are not included. User messages and the current component tree
  are still sent to the configured provider when the user explicitly sends a prompt.
- The model returns a title, component array, and an optional `newComponents` array of new
  `design`-format custom components. Each new component must use a fresh id (never overwriting an
  existing component) and pass `ComponentJson.check` + `CustomComponents.check` with the live brand.
  The server validates all `custom` component references in the merged screen against existing plus
  newly created components, publishes the brand-new components (which cannot affect any existing
  live screen), and saves the screen as a draft. The screen id and all other stored screen
  configuration remain server-owned.
- An AI edit never publishes the screen. The editor refreshes from the saved draft; only the newest
  AI response can be undone, and only if the stored draft still matches that response. Undo restores
  the exact previous draft (or discards the generated draft to return to the prior live screen) and
  removes any `createdComponents` from that turn that are no longer referenced by any screen.
- Validation errors are shown in the chat and can be sent back to the model with “Ask AI to fix.”

## Consequences

- AI output receives exactly the same validation as hand-authored screens; apps continue serving
  the live screen until an editor explicitly publishes.
- The model cannot configure a new data source or change existing source credentials. Users set
  up and edit sources in the visual editor; AI can refer to their names and to the user's prompt.
- Undo is intentionally limited to the newest AI response and refuses to overwrite subsequent
  edits.

## How to verify it still holds

```bash
./gradlew :server-admin:test --tests '*ScreenAiTest*'
./gradlew :server-admin:playwrightTest --tests '*VisualEditorPlaywrightTest*'
```
