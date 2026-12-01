# T-062 — AI-generated screen layout in the visual editor

Status: done (`10a6bcf`) · Roadmap: Etap 8 (T-033) · Depends on: existing component AI · Module: server-admin

## Goal

From `admin:visual.panel.screen`, let an editor describe a whole screen and have AI create its
title, components and layout as a validated draft.

## Design

- Reuse the configured `ComponentAiClient` and its Ollama/OpenAI-compatible transports.
- Send the current title and component tree, brand colors, user messages, and only the names of
  existing sources, parameters, values and custom components. Never send source URLs, headers or
  credentials.
- Accept only a generated title and component list; merge them into the latest stored screen so
  its id and every other configuration field remain unchanged. Reject stale requests and validate
  the entire merged screen through `ScreenJson.check`.
- Save valid output as a draft, refresh the server-rendered tree, and allow undo of the newest AI
  response only if the stored draft still matches it. Publishing stays manual.

## Acceptance criteria

- A configured editor can generate a valid screen layout; the result appears in the visual tree and
  in the saved draft, while the live screen stays unchanged.
- Source configuration is preserved and its URL/header values are absent from the model prompt.
- Invalid output and stale edits are rejected; an editor can safely undo the latest generated draft.
- Unit/integration and Playwright coverage pass.

## Docs to update

`server-admin/AGENTS.md`, `docs/admin-editor.md`, `docs/admin-ui-map.md`, the AI privacy ADR and
feature checklist.

## Out of scope

AI-created/edited data sources, brand palette suggestions (remaining T-033 work), automatic
publishing, and changing the component-level AI workflow.
