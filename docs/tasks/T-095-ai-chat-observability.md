# T-095 — AI chat observability: per-turn traces and a provider probe

Status: in progress (owner request 2026-12-20) · Roadmap: quality (T-079/T-080 follow-up) ·
Depends on: T-079, T-080 · Module: server-store, server-admin, server-mcp

## Goal

Make AI chat errors trackable and fixable: every AI turn records a diagnostic trace (provider,
model, payload size, status, latency, detail), the Agents panel shows recent traces, and a
"Test provider" probe reports exactly what the provider does to a canary message — so the next
provider-side surprise is diagnosed in minutes instead of by recreating throwaway servers.

## Why

The 2026-12-20 `[PERSON_NAME]` incident: OpenRouter's PII guardrail (Presidio NER) replaced short
Polish user messages with redaction placeholders before the model saw them. Nothing recorded what
the provider received or returned, so the diagnosis needed a throwaway `server-app` on a spare port
plus a fake OpenAI stub to capture payloads. T-080 lessons cover screen-JSON validation errors;
this covers the chat/pipeline class of errors. Owner, 2026-12-20: "musimy znaleźć jakiś sposób
żeby poprawiać te błędy z chatu".

## Design

- **Trace per turn** (both AI entry points share `screenAiTurn`, so one record point): new
  `ai_turn_traces` table via migration v10 (`MigrationV10.kt`, `SCHEMA_VERSION = 10`):
  `id`, `app_id`, `screen_id`, `user_id`, `turn_id` (nullable), `provider`, `model`,
  `request_bytes`, `messages_count`, `status` (`ok` | `question` | `invalid` | `failure` |
  `redacted`), `latency_ms`, `detail` (first error line or the redaction token — never user text),
  `created_at`. Per-app, like `screen_chat_turns`.
- **Store:** `AiTraceStore.kt` in server-store (pattern: `AiLessonStore.kt`) + a table in
  `Tables.kt`; `append`, `list(appId?, limit)`.
- **Redaction detection moves out of `MobileChat.kt`** into a shared spot (e.g. `AiTraces.kt` in
  server-admin): `PROVIDER_REDACTION_TOKENS` + `providerRedactionWarning` stay as they are
  behaviour-wise (the chat event note from 6c147fc), and now also set the trace status `redacted`.
- **Agents panel:** "AI traces" section on `/admin/agents` (last ~50, newest first): status badge,
  app/slug, screen, model, latency, detail, time. Editors see it like the lessons.
- **Probe:** a "Test provider" button on the Agents page and MCP tool `ai_probe`: send a canary
  through `ComponentAiClient` (a Polish phrase plus a fake name/email/phone) and report what came
  back — whether the provider altered it (redaction), failed, or echoed it; status + latency.
  The probe never stores user text; its result is a trace row with `screen_id` = `__probe__`.
- **MCP:** `get_ai_traces(app?, limit?)` (viewer) and `ai_probe` (editor) in `ScreenAuthoring` +
  `AgentAuthoring` + `ComposeCastMcp.kt`.
- Privacy: traces keep sizes/statuses/details, never message bodies or provider payloads.

## Steps (files to touch)

- `server-store`: `MigrationV10.kt`, `Tables.kt` (`AiTurnTraces`), `AiTraceStore.kt`,
  `StoreDatabase.kt` (`SCHEMA_VERSION = 10`), tests (`AiTraceStoreTest`, migration v9→v10 in
  `StoreDatabaseTest`/`MigrationV9Test` style).
- `server-admin`: `AiTraces.kt` (tokens + detection, moved from `MobileChat.kt`), trace recording
  in `ScreenAiTurn.kt`, Agents page section (`AgentsPages.kt`, `agents.ftl`), probe backend,
  `AgentAuthoring.kt` additions.
- `server-mcp`: `ScreenAuthoring.kt` + `ComposeCastMcp.kt` (`get_ai_traces`, `ai_probe`),
  `McpEndpointTest`.
- Docs: `server-store/AGENTS.md`, `server-admin/AGENTS.md`, `server-mcp/AGENTS.md`,
  `docs/guides/mcp-agents.md` (tool table), `docs/history.md`, `docs/feature-checklist.md`,
  this file (status), `docs/tasks/README.md` (row).

## Acceptance criteria

- [ ] Every AI turn (editor chat and phone chat) writes a trace with the right status; a reply that
  quotes a redaction token the user never sent yields `redacted`.
- [ ] `/admin/agents` shows the traces section; Playwright covers it.
- [ ] `ai_probe` against a fake provider that redacts reports the alteration; against a healthy
  fake it reports ok. MCP `get_ai_traces` returns recent traces.
- [ ] Migration v9 → v10 on an existing database keeps chat turns and lessons.
- [ ] `./scripts/verify.sh` green; `:server-admin:playwrightTest` green.

## Verification

```bash
./gradlew :server-store:test :server-admin:test :server-mcp:test
./gradlew :server-admin:playwrightTest
./scripts/verify.sh
```

## Docs to update

The `AGENTS.md` files listed above, `docs/guides/mcp-agents.md`, `docs/history.md`,
`docs/feature-checklist.md`, this file.

## Out of scope

- Storing raw payloads or user/provider message bodies (privacy).
- Changing provider configuration automatically; the probe only reports.
- UI for editing/deleting traces.