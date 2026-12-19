# T-084 — MCP tools for agents: edit screens from Claude Code (or any agent), see them on the phone

Status: needs design detail (owner: the three questions below) · Roadmap: S2c (owner 2026-12-19) ·
Module: new `server-mcp`, server-admin, server-store, server-app

## Goal (owner)

"I like MCP tools for agents" (2026-12-19, after a look at
[yschimke/livery](https://github.com/yschimke/livery)'s `livery-mcp`). A developer points their agent
(Claude Code, Cursor, any MCP client) at their compose-cast server. The agent reads the screen
format, the live screens, custom components and data-source *names*, writes a screen as a
**draft**, validates it, looks at the rendered phone image, and the developer sees the draft
**live on their phone** (Preview app) while the agent iterates. Publishing stays a human step
unless the owner decides otherwise.

The second authoring path next to the phone chat (T-079): there the server's own LLM writes the
screen; here the developer's agent does it, the server only offers tools. No LLM runs on the
server for this.

## What already exists (reuse, don't rebuild)

- **Auth:** `AdminAuth`, roles `viewer` / `editor` / `admin` (ADR 0016), bearer tokens for the phone
  (`/admin/api/mobile/login`, `MobileApi.kt`, same `sessions` rows as panel cookies).
- **Model + checks:** `ScreenJson` / `ScreenDefinition.problems()`, `ComponentJson.check`,
  `CustomComponents.check` (what the AI turn uses, `ScreenAiProposals.kt`), registry build before
  publish (`AdminScreens.publish`).
- **Store:** `ScreenStore.saveDraft` / `publish` / `history`; `ScreenPublishing`.
- **Preview:** `PhoneRenderer` (PNG + layout nodes, `PhonePreview.kt`, T-048) when the renderer is
  configured; otherwise the decoded RC tree (`RemoteComposeRenderer.describe`). Live draft previews
  on the phone: `PreviewScreens` (`__preview-…`, ADR 0027/0030) + `/connect` link and QR (ADR 0026).
- **Reference text:** `docs/screen-json-format.md`, the component catalog and prompt rules the screen
  AI already sends (`ScreenAi.kt`), approved AI lessons (T-080).
- **Rules to keep:** ADR 0036 — never expose data-source URLs, headers or credentials; never
  overwrite existing custom components; id and server-owned configuration stay server-owned.

## Design (proposal)

- **Module `server-mcp`** (ADR 0023: one feature = one module) on the official Kotlin MCP SDK
  (`io.modelcontextprotocol:kotlin-sdk-server`, 0.16.0 on 2026-12-19; **spike first**: does it build with
  Kotlin 2.4.21 / Ktor 3.6.1?). Mounted by `server-app` in admin mode only, at `/admin/api/mcp`,
  Streamable HTTP transport. `server-mcp` depends on interfaces passed in (like `MobileApi`), never on
  `server-admin` internals.
- **Client setup** (what the guide shows):
  `claude mcp add --transport http composecast https://<server>/admin/api/mcp --header "Authorization: Bearer <token>"`.
- **Tools v1:**

  | Tool | Role | What |
  |---|---|---|
  | `get_format` | viewer | screen JSON reference + component catalog + approved lessons (the same text the screen AI gets) |
  | `list_screens` / `get_screen(id)` | viewer | ids, titles, status, home; draft and live JSON |
  | `list_components` | viewer | custom components: id, description, args spec |
  | `list_data_sources` | viewer | names, parameters, sample field paths — **no URLs, headers, credentials** (ADR 0036) |
  | `get_brand` | viewer | brand colors and fonts |
  | `validate_screen(json)` | viewer | every problem, with the JSON path; builds the registry dry-run like publish |
  | `render_preview(json or id, dark?)` | viewer | phone PNG (MCP image content) + layout nodes; without a renderer the RC tree as text |
  | `save_draft(id, json, title?)` | editor | validate, then `saveDraft`; new id = new screen; history records "agent:<token name>" |
  | `phone_preview_link(id)` | editor | `/connect` link (+ QR as image) that opens the live draft in the Preview app; it updates on every `save_draft` |
  | `publish(id)` | see Q1 | only if the owner allows it |
- **Resources:** `composecast://format`, `composecast://screens/{id}` (read-only mirrors of the tools,
  for clients that prefer resources).
- **Limits:** rate limit per token, max JSON size as the panel, PNG max width 1080 px.

## Questions for the owner (answer before `ready`)

1. **Publish:** may an agent publish? (a) never: drafts only, a person publishes in the panel or the
   phone (recommended: same rule as the screen AI, ADR 0036); (b) only with a token that has an explicit
   "may publish" flag; (c) any editor token.
2. **Tokens:** (a) personal agent tokens created in the panel (Users → "Agent tokens": name, role ≤
   your own, expiry, revoke; hashed in `server-store`; recommended); (b) reuse the phone login token
   (expires, tied to a password sign-in, awkward for CLI config).
3. **Local mode:** also ship a stdio `composecast-mcp` that works on a files-mode data dir (validate
   and render `screens/*.json` in a repository, no server, like `livery-mcp`)? Recommended: later,
   after the HTTP server proves useful.

## Steps (after the answers)

1. Spike: MCP SDK + Ktor 3.6 + Kotlin 2.4 in `server-mcp`; one `ping`-like tool reachable from
   Claude Code. ADR (new module, transport, auth, publish rule).
2. Tokens (per Q2): `server-store` table + schema bump, panel UI (Playwright), bearer check.
3. Read + check tools (`get_format` … `render_preview`), unit tests with the SDK's in-process client.
4. Write tools: `save_draft`, `phone_preview_link`, (`publish` per Q1); history attribution.
5. E2E: Claude Code against a local admin-mode server builds a two-screen flow from a sentence;
   the draft is followed live in the Preview app on the emulator (Maestro screenshot).
6. Docs: `docs/guides/agents-mcp.md` (setup for Claude Code / Cursor, token, tools, limits), README
   section, `server-mcp/AGENTS.md`, root `AGENTS.md` module map, feature checklist, history.

## Not in scope

- An LLM on the server (that is the phone chat, T-079).
- Changing data sources or brand from MCP (read-only in v1).
- Signing or catalogs à la livery (compose-cast serves its own screens over HTTPS).
