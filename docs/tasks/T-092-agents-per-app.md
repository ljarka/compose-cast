# T-092 — Several apps per server: agent tokens and the phone authoring chat per app

Status: queued (after T-091) · ADR [0062](../decisions/0062-several-apps-per-server.md) · Roadmap: M4 ·
Depends on: T-091 · Module: server-mcp, server-admin, app-authoring, docs

## Goal

An agent (Claude Code over MCP) and the phone authoring chat (T-079) work on one chosen app.

## Do

1. Agent tokens: created on the app's Agents page, bound to that app (`agent_tokens.app_id`, T-089);
   the token's role is `min(token, the account's role in that app)`. `/admin/api/mcp` resolves the
   app from the token; `ScreenAuthoring` is per app. The `claude mcp add` snippet names the app
   (e.g. server name `compose-cast-allegro`). Tool descriptions mention which app they edit
   (`get_app` or the app in `get_brand`'s result).
2. Mobile API (`/admin/api/mobile`, authoring chat): the app comes with each request
   (`/admin/api/mobile/apps/{slug}/…`, or a header the client always sends — pick one and record
   it in `server-admin/AGENTS.md`); sign-in returns the apps the user may edit.
3. `app-authoring`: uses the app the Preview app is connected to (T-093 supplies it; until then the
   default app); a user without a role in that app sees "no access to <app>".

## Done when

- Tests: a token of app A cannot read or write app B; MCP `list_screens` lists only its app; the
  mobile API refuses another app's screen.
- `docs/guides/mcp-agents.md` updated (one token per app), `server-mcp/AGENTS.md`,
  `app-authoring/AGENTS.md`, history.

## Next

T-093 (Preview app: choose the app).
