# T-092 — Several apps per server: multi-app MCP and phone authoring chat

Status: done · ADR [0062](../decisions/0062-several-apps-per-server.md) · Roadmap: M4 ·
Depends on: T-091 · Module: server-mcp, server-admin, app-shell, app-authoring, docs

## Goal

An agent (Claude Code over MCP) works across the server's apps with one shared server-level token
(owner 2026-12-20), and the phone authoring chat (T-079) stays signed in per server while editing
screens of the chosen app.

## Do

1. **Server-wide MCP agent tokens (owner 2026-12-20):** agent tokens are shared per server (managed
   on `/admin/agents` in the top-level menu, not per app); `AgentTokens` uses the server-wide token
   list (no `app_id` filter). On each MCP call, the effective role for an app is
   `min(token.role, effectiveAppRole(user, app))`.
2. **Multi-app MCP tools (`server-mcp` + `AgentAuthoring`):**
   - Add `list_apps` returning `[{slug, name, default, role}]` (the token's effective role per app).
   - Every app-scoped tool (`list_screens`, `get_screen`, `list_components`, `get_brand`,
     `get_navigation`, `validate_screen`, `render_preview`, `save_draft`, `phone_preview_link`,
     `set_navigation`, `publish`) accepts an optional `app` slug (default = the server's default
     app).
   - Write tools are exposed when `token.role.canEdit` and the account can edit at least one app;
     invoking a write tool on an app where the account is read-only (`viewer`) returns a clear
     error. `phone_preview_link` points to `<server>/{slug}/connect?screen=…`.
3. **Mobile API (`/admin/api/mobile`, authoring chat):** mounted at the **server root** (one login
   session per server across all apps — never logs out when switching apps); sign-in (`POST /login`)
   and `GET /me` return the server's apps with the user's effective role per app; app-scoped routes
   live under `/admin/api/mobile/apps/{slug}/screens…` and `/admin/api/mobile/apps/{slug}/brand`
   (with legacy `/screens…` and `/brand` aliases forwarding to the default app); mutating calls on
   an app where the user is `viewer` return `403 read_only`; AI lessons endpoints stay server-wide
   (`/admin/api/mobile/lessons/{lesson}/approve|dismiss`, plus legacy per-screen paths).
4. **`ShellExtension` (`app-shell`) & `app-authoring`:** pass both `serverRootUrl` (for
   `/admin/api/mobile` and `TokenStore` so switching apps keeps the session) and `appSlug` (the app
   the Preview app is connected to; T-093 supplies it, until then null = default app). Switching
   apps in the Preview app keeps the user signed in and lets them chat/edit screens of the active
   app; on an app where the user is read-only (`viewer`), show "Read-only access to <app>".

## Done when

- Tests: `list_apps` returns all apps with effective roles; a shared MCP token reads app A and app B
  with `app`, writes only on apps where the account has edit access, and is refused on read-only
  apps; the mobile API isolates screens and chat turns per app and refuses writes on read-only apps.
- `docs/guides/mcp-agents.md`, `docs/mobile-api.md`, `server-mcp/AGENTS.md`, `server-admin/AGENTS.md`,
  `app-authoring/AGENTS.md`, `docs/history.md` updated.

## Next

T-093 (Preview app: choose the app).
