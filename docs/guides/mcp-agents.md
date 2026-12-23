# Let your AI agent edit screens (MCP)

An admin-mode compose-cast server offers **MCP tools** at `/admin/api/mcp`
([ADR 0060](../decisions/0060-mcp-tools-for-agents.md), T-084). Your agent (Claude Code, Cursor, any
MCP client with Streamable HTTP) reads the screen format and your screens, writes drafts, checks and
renders them, and publishes when you say so.

## 1. Create a token

Admin panel → **Agents** (`/admin/agents`) → *Agent tokens (MCP)* (users with edit access to at
least one app) → name, role, validity → **Create token**. One token is **shared across all apps on
the server** (ADR 0062, T-092): on each app its effective role is
`min(token role, your role on that app)`. The token (`cca_…`) is shown **once**, with the command
for Claude Code:

```bash
claude mcp add --transport http compose-cast https://<your server>/admin/api/mcp \
  --header "Authorization: Bearer cca_…"
```

Other clients: Streamable HTTP, URL `https://<your server>/admin/api/mcp`, header
`Authorization: Bearer cca_…`. Without HTTPS the endpoint refuses, like the login
(`COMPOSECAST_ADMIN_ALLOW_HTTP=true` for local tests; `localhost` always works).

- **Role:** `viewer` reads, checks and renders; `editor` also saves drafts and publishes on apps
  where your account has `editor` or `admin` access (apps where you are read-only stay read-only).
  Never more than your own role; if your account loses edit access, its tokens do too.
- **Revoke** a token on the same page. Tokens of a removed account stop working.

## 2. Tools

Every app-scoped tool accepts an optional `app` slug (default = the server's default app; call
`list_apps` to discover slugs and your effective role on each).

| Tool | Role | What |
|---|---|---|
| `get_format` | viewer | The screen JSON reference ([screen-json-format.md](../screen-json-format.md)) + this server's notes and approved AI lessons |
| `list_apps` | viewer | All apps on the server (`slug`, `name`, `default`, and your effective `role` on each) |
| `list_screens(app?)`, `get_screen(id, app?)` | viewer | Ids, titles, status, home; draft and live JSON |
| `list_components(app?)`, `get_brand(app?)` | viewer | Custom components with params; brand colors (light/dark) |
| `validate_screen(id, json, app?)` | viewer | Every problem with its JSON path; nothing saved |
| `render_preview(id, json?, dark?, app?)` | viewer | Phone PNG + laid-out nodes (with the preview renderer), else the RC tree |
| `get_navigation(app?)` | viewer | The app's bottom navigation bar (`NavigationConfig`, T-086); screens set their native toolbar with `toolbar` |
| `save_draft(id, json, app?)` | editor | Validates and saves the draft; a new id creates the screen. Apps keep the published version |
| `phone_preview_link(id, app?)` | editor | A `/{slug}/connect` link for the Preview app; the phone follows every later `save_draft` |
| `publish(id, app?)` | editor | Publishes the draft, like the panel's Publish |
| `set_navigation(json, app?)` | editor | Replaces the bottom navigation bar and makes it live at once (items must open published screens) |
| `get_component(id, app?)`, `list_media(app?)`, `get_brand(app?, full=true)` | viewer | A custom component's draft/live definition; the app's images and 3D models (`/media/<id>`); the stored `BrandConfig` (T-094) |
| `save_component(id, json, app?)`, `publish_component(id, app?)` | editor | Custom components: checked draft, then live for the app's screens |
| `add_media(base64, description?, app?)`, `copy_media(from_app, id, app?)` | editor | Store a PNG/JPEG/WebP image or a `.glb` 3D model (≤ 5 MB) or copy one from another app; use the returned `/media/<id>` |
| `set_home_screen(id, app?)` | editor | Makes a published screen the app's home |
| `delete_screen(id, app?)` | editor | Deletes a screen with its draft and history (not the home screen or a navigation target); other apps keep theirs |
| `set_brand(json, app?)` | app admin | Replaces the brand (`BrandConfig`: name + colors), live at once; the name renames the app |
| `create_app(slug, name, template?)` | server admin token | A new app, empty or from a bundled template ([ADR 0063](../decisions/0063-mcp-builds-whole-apps.md)); deleting apps stays in the panel |
| `get_ai_traces(app?, limit?)` | viewer | Recent AI chat & provider probe diagnostic traces (sizes, statuses, latency, detail — never user message bodies; T-095) |
| `ai_probe` | editor | Sends a canary (Polish phrase + fake name/email/phone) to the configured AI provider and reports ok/redacted/failure + latency, recording a `__probe__` trace (T-095) |

`json` may be the screen object itself or that object as a string.

## 3. Data sources stay on the server

Data sources (`data`: URLs, headers, `{{secret.*}}`) are set up in the panel. Agents see only their
names; `save_draft` always keeps the stored ones. Reuse them by name in bindings (`{{w.temp}}`).

## Example

> Create a screen `contacts` titled "Address book" with a host list `contacts` (name, phone, city),
> show it on my phone, and publish it when it looks right.
