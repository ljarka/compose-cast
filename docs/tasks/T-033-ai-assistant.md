# T-033 — AI assistant in the panel (optional, the user's own API key)

Status: dropped (ADR 0040; AI screen layout shipped in T-062) · Roadmap: Etap 8 · Depends on: T-029, T-031 · Module: server-ai, server-admin

## Goal
Remaining scope: let the configured AI assistant restyle the app brand and suggest a `BrandConfig`
palette. Screen-level creation/layout is implemented separately in
[T-062](T-062-ai-screen-layout.md) ([ADR 0036](../decisions/0036-ai-screen-authoring.md)).

## Why
Self-hosted fits "bring your own key": the key stays on the user's server. The strict model plus
`problems()` validation makes the generated output safe.

## Design
- Reuse the existing AI settings (`ai.provider`, `ai.baseUrl`, `ai.model`, `ai.apiKey`) and
  server-side Ollama/OpenAI-compatible client.
- For screen generation, see T-062 and ADR 0036: configured provider, explicit user prompt,
  server-owned screen config, validation, draft-only save and guarded undo.
- For this remaining task, send only the requested brand fields and current palette to the model;
  validate the returned suggestion with `BrandConfig.problems()`. Never publish automatically.

- **Custom components (T-049, ADR 0033):** a chat that writes a component body in RC JSON. The
  prompt is the definition format, the whitelist and the Compose modifier order. The loop feeds back
  parser/whitelist errors (with `ContextPath`) and the `preview-renderer` PNG. Saving creates a
  draft definition, never a published one.

## Acceptance criteria
- With AI configured, an editor can request a palette suggestion and receives a valid
  `BrandConfig` proposal without saving/publishing it automatically.
- Without AI configured, the brand suggestion UI is unavailable.
- A unit test with a fake provider covers parsing and validation.

## Docs to update
Admin Settings UI map, tests, and history. No server-AI module or environment-variable migration
is planned unless the owner asks for it; current provider settings are configured in Settings.
