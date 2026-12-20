# T-094 — MCP: create apps, brand, home screen, custom components and media

Status: done · ADR [0063](../decisions/0063-mcp-builds-whole-apps.md) · Builds on T-084, T-092 ·
Module: server-mcp, server-admin, server-store, docs

## Goal (owner)

"Dlaczego MCP nie potrafi dodawać aplikacji? … To zaimplementuj to" (2026-12-20): moving InPost and
the Address book into apps of their own had to bypass MCP because no tool created an app or copied
its brand, components and images.

## Done

1. `ScreenAuthoring` (server-mcp): `canAdmin`, `templates`, `createApp`, `brandConfig`, `setBrand`,
   `setHome`, `component`, `saveComponent`, `publishComponent`, `media`, `addMedia`, `copyMedia`
   (defaults keep other implementations compiling); `AgentCaller.isServerAdmin`.
2. Tools in `ComposeCastMcp`: `get_component`, `list_media`, `get_brand(full)` (read);
   `set_brand` (app admin), `set_home_screen`, `save_component`, `publish_component`, `add_media`,
   `copy_media` (editor); `create_app` (server admin token only).
3. `AgentAuthoring` (server-admin) implements them through the panel's functions;
   `MediaStore.list()` (server-store).
4. Tests: `McpEndpointTest` (tool lists by role), `AgentTokensTest` (the whole flow, editor limits).
5. Docs: [guide](../guides/mcp-agents.md), module `AGENTS.md`, feature checklist, history.

6. Follow-up (owner 2026-12-20): `delete_screen` (editor), the panel's delete scoped to one app.

## Not done (on purpose)

- `delete_app`: stays in the panel (ADR 0063 §2).
- Data sources: still panel-only (ADR 0060 §6).
