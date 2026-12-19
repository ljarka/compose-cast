# Let your AI agent edit screens (MCP)

An admin-mode compose-cast server offers **MCP tools** at `/admin/api/mcp`
([ADR 0060](../decisions/0060-mcp-tools-for-agents.md), T-084). Your agent (Claude Code, Cursor, any
MCP client with Streamable HTTP) reads the screen format and your screens, writes drafts, checks and
renders them, and publishes when you say so.

## 1. Create a token

Admin panel → **Agents** (`/admin/agents`) → *Agent tokens (MCP)* (editors and admins) → name, role, validity →
**Create token**. The token (`cca_…`) is shown **once**, with the command for Claude Code:

```bash
claude mcp add --transport http composecast https://<your server>/admin/api/mcp \
  --header "Authorization: Bearer cca_…"
```

Other clients: Streamable HTTP, URL `https://<your server>/admin/api/mcp`, header
`Authorization: Bearer cca_…`. Without HTTPS the endpoint refuses, like the login
(`COMPOSECAST_ADMIN_ALLOW_HTTP=true` for local tests; `localhost` always works).

- **Role:** `viewer` reads, checks and renders; `editor` also saves drafts and publishes. Never more
  than your own role; if your account is demoted, its tokens are too.
- **Revoke** a token on the same page. Tokens of a removed account stop working.

## 2. Tools

| Tool | Role | What |
|---|---|---|
| `get_format` | viewer | The screen JSON reference ([screen-json-format.md](../screen-json-format.md)) + this server's notes and approved AI lessons |
| `list_screens`, `get_screen(id)` | viewer | Ids, titles, status, home; draft and live JSON |
| `list_components`, `get_brand` | viewer | Custom components with params; brand colors (light/dark) |
| `validate_screen(id, json)` | viewer | Every problem with its JSON path; nothing saved |
| `render_preview(id, json?, dark?)` | viewer | Phone PNG + laid-out nodes (with the preview renderer), else the RC tree |
| `get_navigation` | viewer | The app's bottom navigation bar (`NavigationConfig`, T-086); screens set their native toolbar with `toolbar` |
| `save_draft(id, json)` | editor | Validates and saves the draft; a new id creates the screen. Apps keep the published version |
| `phone_preview_link(id)` | editor | A `/connect` link for the Preview app; the phone follows every later `save_draft` |
| `publish(id)` | editor | Publishes the draft, like the panel's Publish |
| `set_navigation(json)` | editor | Replaces the bottom navigation bar and makes it live at once (items must open published screens) |

`json` may be the screen object itself or that object as a string.

## 3. Data sources stay on the server

Data sources (`data`: URLs, headers, `{{secret.*}}`) are set up in the panel. Agents see only their
names; `save_draft` always keeps the stored ones. Reuse them by name in bindings (`{{w.temp}}`).

## Example

> Create a screen `contacts` titled "Address book" with a host list `contacts` (name, phone, city),
> show it on my phone, and publish it when it looks right.
