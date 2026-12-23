# server-mcp — AGENTS.md

MCP tools for agents (T-084, [ADR 0060](../docs/decisions/0060-mcp-tools-for-agents.md)): a
developer's agent (Claude Code, Cursor, any MCP client) reads the screen format and the screens,
writes drafts, checks and renders them, and publishes. This module only speaks MCP; the server
behind the tools is the `ScreenAuthoring` interface, implemented by `server-admin`
(`AgentAuthoring`), which mounts the endpoint at `/admin/api/mcp` in admin mode. User guide:
[docs/guides/mcp-agents.md](../docs/guides/mcp-agents.md).

## Files

| File | Purpose |
|---|---|
| `ScreenAuthoring.kt` | The interface the tools call (one instance per request) + its data types: `AppSummary`, `ScreenSummary`, `ScreenSource` (data sources as names), `ComponentSummary`, `CheckResult`, `RenderResult`, `PreviewLink`, `AgentCaller` (history label, `canEdit`, T-094 `isServerAdmin`), `McpSession`; T-092: `apps()`, `forApp(slug)`, `canEdit()`; T-094: `building()` → `AppBuilding` (create app, brand, home, components, media; defaults refuse) with `ComponentSource`, `MediaSummary`, `MediaResult`; T-095: `aiTraces(app?, limit)` → `AiTraceSummary`, `suspend fun probeAi()` → `AiProbeResult` |
| `ComposeCastMcp.kt` | `server(authoring, caller)`: the SDK `Server` with the tools — read: `get_format` (bundled `docs/screen-json-format.md` + `formatNotes()`), `list_apps` (T-092), `list_screens`, `get_screen`, `list_components`, `get_brand`, `validate_screen`, `render_preview` (PNG as image content + text), `get_navigation` (T-086), `get_ai_traces` (T-095); write, only for `canEdit` and checked per app (`target.canEdit()`): `save_draft`, `phone_preview_link`, `publish`, `set_navigation` (live at once), `ai_probe` (T-095); T-094 ([ADR 0063](../docs/decisions/0063-mcp-builds-whole-apps.md)): read `get_component`, `list_media`, `get_brand(full)`; write `set_home_screen`, `delete_screen`, `save_component`, `publish_component`, `add_media`, `copy_media` (images, `.glb` models), `set_brand` (app admin, `canAdmin()`), and `create_app` only when `AgentCaller.isServerAdmin`. Every app-scoped tool accepts optional `app` (default = server's default app); `json` arguments may be an object or a string |
| `McpRoute.kt` | `Route.mcpEndpoint(path, authenticate)`: stateless Streamable HTTP, JSON responses (a `StreamableHttpServerTransport` without session id per POST, closed after it), requests ≤ 8 MB (a 5 MB file of `add_media` in base64; the SDK's default is 4 MB); `McpJsonResponses` serializes its answers with `McpJson` in the send pipeline's `Before` phase; GET/DELETE → 405 |

Resources: `processResources` copies `docs/screen-json-format.md` to `composecast/` (the server
image copies that file, `.dockerignore` exception).

## Decisions

- **Official Kotlin MCP SDK** (`io.modelcontextprotocol:kotlin-sdk-server`, catalog `mcp-sdk`). Its
  `Application.mcpStatelessStreamableHttp` is not used: it mounts on the application and installs its
  JSON there (ADR 0060); `mcpEndpoint` is the same code on a route.
- **Stateless:** nothing outlives a request, every POST carries its bearer token; no SSE, no sessions.
- **The host's JSON is untouched.** Ktor forbids `ContentNegotiation` on the application and a route
  at once, and moving the host's to the routing root broke `StatusPages` answers (406). So MCP
  answers become `TextContent` before `ContentNegotiation` (`Transform`) runs; it skips finished content.
- **No auth here:** `authenticate` (from the host) resolves the token or answers 401/403 itself.
- **Tools never see secrets:** the host keeps data sources out (`ScreenAuthoring` contract).
- Depends on no compose-cast module (ADR 0023 R10: `server-admin` may depend on it).

## Tests

`McpEndpointTest`: JSON-RPC over the Ktor test host with a fake `ScreenAuthoring` and a pretty app-wide JSON
(like `server-app`; asserts `"jsonrpc":"2.0"`, which only `McpJson` writes): initialize, viewer vs editor tool lists, format + notes,
image content, object or string `json`, 401. End to end with the real backend: `server-admin`'s
`AgentTokensTest` and `AgentTokensPlaywrightTest`.
