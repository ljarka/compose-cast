# 0063 — MCP agents build whole apps (apps, brand, home screen, components, media)

- Status: Accepted (2026-12-20, owner)
- Date: 2026-12-20
- Builds on: [0060](0060-mcp-tools-for-agents.md) (MCP tools, agent tokens),
  [0062](0062-several-apps-per-server.md) (several apps per server, roles per app)

## Context

The owner asked an agent to move the InPost screen and the Address book (from a separate server)
into apps of their own over MCP (2026-12-20). The tools of ADR 0060 / T-092 could only list apps and
write screens and navigation: no tool created an app, set its brand or home screen, wrote a custom
component or stored an image, so the move had to go straight into the database. Nothing in ADR 0060
or 0062 excluded these tools; they had simply not been planned when MCP was screen-only.

## Decision

1. **New MCP tools** (T-094), same checks and publishing as the panel (`AgentAuthoring` calls the
   panel's own functions: `validateNewApp`, `applyTemplateToNewApp`, `BrandConfig.problems`,
   `publishBrand`, `setHome`, `checkComponent`, `publishComponent`, the media store):
   - read (viewer): `get_component`, `list_media`; `get_brand` takes `full` for the stored
     `BrandConfig`;
   - write (editor of the app): `set_home_screen`, `save_component`, `publish_component`,
     `add_media` (base64 PNG/JPEG/WebP ≤ 5 MB, sniffed, `img-<hex>.<ext>`), `copy_media` (same id
     from another app on the server);
   - `set_brand` needs **admin of the app** (as the panel's Settings); its `name` renames the app;
   - `create_app` (empty or from a bundled template) is offered only to an **admin token of a server
     admin** (`AgentCaller.isServerAdmin`), like the panel's Create app.
2. **Deleting an app stays in the panel** (trash icon + typing the slug): a destructive, rare action
   is not worth an agent tool. **Deleting a screen is a tool** (`delete_screen`, editor; owner
   2026-12-20, after moving screens out of the default app): exactly the panel's delete
   (`publishing.delete`: not the home screen, not a navigation target), scoped to one app.
3. **Data sources stay out** (ADR 0060 §6 unchanged): agents still see names only and never create
   or change them.

## Consequences

- An agent can rebuild an app from another server (screens with `get_screen` → `save_draft`,
  components, images, brand, navigation, home) without touching the database.
- A screen copied between apps loses its data sources (they are server-owned); the agent must tell
  the owner to set them up in the panel.
- `ScreenAuthoring` grew default methods, so other implementations (tests) keep compiling.

## How to verify it still holds

- `server-mcp` `McpEndpointTest`: viewer < editor < server admin tool lists (`create_app` only for
  the last).
- `server-admin` `AgentTokensTest`: an admin token creates an app, sets a checked brand (renaming
  the app), saves and publishes a component in that app only, adds and copies media, and sets a
  published home screen; an editor token gets no `create_app` and cannot change the brand.
