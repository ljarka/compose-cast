# 0060 — MCP tools for agents: `server-mcp`, personal agent tokens, stateless HTTP

- Status: Accepted (2026-12-19, owner: T-084 decisions 1–3)
- Date: 2026-12-19
- Builds on: [0016](0016-admin-storage-sqlite.md) (accounts, roles), [0023](0023-module-structure.md)
  (one feature = one module), [0036](0036-ai-screen-authoring.md) (data sources stay on the server)

## Context

The owner wants to point their own agent (Claude Code, Cursor, any MCP client) at a compose-cast
server: read the format and the screens, write a draft, check it, look at it, publish (T-084). The
phone chat (T-079) already does this with the server's own LLM; here the server offers tools only.

Verified on 2026-12-19:

- `io.modelcontextprotocol:kotlin-sdk-server` **0.16.0** (Maven Central) needs Kotlin 2.4.21 and
  Ktor ≥ 3.5.2; it resolves to the project's Ktor 3.6.1 and builds.
- Its ready-made `Application.mcpStatelessStreamableHttp(path)` mounts on the **application** and
  installs `ContentNegotiation { json(McpJson) }` there. compose-cast's endpoint must sit under
  `/admin` behind its own auth, and the application already has a JSON (pretty printed) that
  JSON-RPC must not use (the SDK warns: wrong nulls/defaults break responses).
- Ktor 3.6.1 refuses a route-scoped plugin installed on both the application and a route
  (`DuplicatePluginException`). Moving `server-app`'s `ContentNegotiation` to the routing root
  (Ktor's hint) changes how errors from `StatusPages` are answered (`RoutingTest`: 406 instead of
  400/404/426/500/502), so that is not an option.
- The transport answers with `call.respond(<JSONRPCMessage>)`; `ContentNegotiation` converts in
  the send pipeline's `Transform` phase and leaves `OutgoingContent` alone.

## Decision

1. **Module `server-mcp`** speaks MCP only: `ComposeCastMcp` (the tools), `Route.mcpEndpoint`
   (transport), the `ScreenAuthoring` interface. It depends on no compose-cast module. `server-admin`
   implements `ScreenAuthoring` (`AgentAuthoring`: the editor's stores, checks and publishing) and
   mounts the endpoint at **`/admin/api/mcp`** in admin mode only.
2. **Transport: stateless Streamable HTTP with JSON responses.** Every POST builds a `Server`, a
   `StreamableHttpServerTransport` without session id, handles one request and closes. No SSE, no
   session store, nothing outlives a request; GET/DELETE answer 405. This is the SDK's own stateless
   endpoint code, put on a route.
3. **MCP's own JSON on its route.** `server-app`'s `ContentNegotiation` stays as it is. The MCP
   route serializes JSON-RPC answers with `McpJson` itself, in the send pipeline's `Before` phase
   (`McpJsonResponses`), so the application's JSON never sees them.
4. **Auth: personal agent tokens** (`agent_tokens`, schema v8). Any editor or admin creates tokens
   for themselves at **Admin → Agents** (`/admin/agents`, which also holds the AI providers and lessons since 2026-12-19; `/admin/tokens` redirects there): name, role up to their own, 30/90/365 days
   or no expiry. Shown once (`cca_` + 256 random bits) with the `claude mcp add` command; stored as
   SHA-256 only; last use recorded (≤ 1 write a minute); revocable; removed with their account. A
   token acts with `min(token role, account's current role)`, so a demoted account's tokens lose
   their write tools. Panel sessions are not accepted. Same HTTPS rule as the login; bad tokens count
   in the login rate limiter.
5. **Tools.** Read (viewer): `get_format` (the bundled `docs/screen-json-format.md` + this server's
   notes and approved AI lessons), `list_screens`, `get_screen`, `list_components`, `get_brand`,
   `validate_screen`, `render_preview` (PNG from the preview renderer with layout nodes, else the RC
   tree). Write (editor, owner decision 1): `save_draft` (a new id creates the screen; the agent's
   open phone preview follows), `phone_preview_link`, `publish` (as the panel: registry built first;
   history says `agent:<token name> (<email>)`). A viewer token is not offered write tools at all.
6. **Data sources are server-owned for agents** (ADR 0036): screens are shown without `data`
   (`dataSources` lists the names), and `validate_screen` / `save_draft` always put the stored `data`
   back, with a note when the agent tried to change it. URLs, headers and `{{secret.*}}` never reach
   an agent.

## Consequences

- An agent gets the exact checks of the panel; nothing it sends bypasses `ScreenJson.check`.
- New data sources are made in the panel, not by agents.
- The server image copies `docs/screen-json-format.md` (`.dockerignore` exception) so `get_format`
  ships the reference of that very build.
- Not yet: per-token rate limits beyond failed auth, resources (`composecast://…`), a local stdio
  mode (owner decision 3: later), a QR image in `phone_preview_link`.

## How to verify it still holds

`./gradlew :server-mcp:test` (protocol over Ktor with a different app-wide JSON: `"jsonrpc":"2.0"` present),
`./gradlew :server-admin:test --tests '*AgentTokensTest'` (panel → token → tools, data sources kept,
demoted account), `./gradlew :server-admin:playwrightTest --tests '*AgentTokensPlaywrightTest'`
(real Netty port).
