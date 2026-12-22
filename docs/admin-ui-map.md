# Admin Panel UI Reference Map

When **Debug mode** is enabled in `/admin/settings` (`AppKeys.DEBUG_MODE` = `admin.debugMode`),
every admin heading and collapsible form group displays a copy button (`<@layout.uid "…"/>` in
`server-admin/src/main/resources/templates/admin/_layout.ftl`). Clicking it copies an `admin:…`
identifier to the clipboard so the owner can point an AI agent straight to that UI section.

Every ID also appears verbatim in its `.ftl` template (`<@layout.uid "…"/>`), so searching the
repo for an ID jumps directly to the exact markup. Keep this table current when adding or renaming
headings in `server-admin`.

## Screens list (`/admin/screens`)

| ID | Template | Handler | Description |
|---|---|---|---|
| `admin:screens.header` | `screens.ftl` | `ScreenPages.kt` | Screens list page title, quick-action cards (Templates, Components; `brandIcon` SVGs in the logo's style), screen cards grid (editors drag cards to reorder; saved per app, admin display only; thumbnails with the app's toolbar and tabs, T-088) |
| `admin:screens.new` | `screens.ftl` | `ScreenPages.kt` | "New screen" creation form (`POST /admin/screens`) |

## Visual screen editor (`/admin/screens/{id}` and `/admin/screens/{id}/visual`)

| ID | Template | Handler | Description |
|---|---|---|---|
| `admin:visual.header` | `visual.ftl` | `VisualPages.kt`, `ScreenPages.kt` | Screen title, status/live badge, Publish & Preview on phone toolbar |
| `admin:visual.phone` | `visual.ftl` | `PhonePreview.kt`, `PreviewHighlight.kt` | Phone preview image with Light/Dark switch; `?node=` frames the selected component (preview only) |
| `admin:visual.preview` | `visual.ftl` | `ScreenPages.kt` | "Preview on your phone" QR code card (`POST …/preview`) |
| `admin:visual.tree` | `visual.ftl` | `VisualPages.kt` | Component tree (`nav.tree`): `.tree-row[data-node]` rows with ▾/▸ `.tree-toggle` (Alt+click = subtree), `.tree-all` Collapse all / Expand all; collapsed paths in `localStorage` |
| `admin:visual.customComponents` | `visual.ftl` | `VisualModel.kt` (`customUses`) | Card under the tree: the custom components the screen uses (×count; click = select the first use, *Edit* = its designer / JSON editor) |
| `admin:visual.errorList` | `visual.ftl` | `VisualModel.kt` (`errorTree`) | *On error* on the same card: the screen's `error` list (shown when a data source fails) and its components — moved out of the tree card; selecting it opens `admin:visual.panel.list` |
| `admin:visual.panel.screen` | `visual.ftl` | `VisualPages.kt` | Screen-level properties form (`?node=`) |
| `admin:visual.screen-ai` | `visual.ftl` | `VisualPages.kt`, `screen-ai.js` | Screen-level AI chat: generate a validated component tree and undo the latest draft change |
| `admin:visual.panel.component` | `visual.ftl` | `VisualPages.kt` | Selected component properties form + Duplicate/Delete menu; a custom one is titled `custom (<id>)` |
| `admin:visual.panel.component.link` | `visual.ftl` | `VisualModel.kt` (`componentLink`) | "Edit component" link of a selected custom component → its designer (`/admin/components/<id>/design`) or JSON editor |
| `admin:visual.panel.source` | `visual.ftl` | `VisualPages.kt` | Selected data source form (`?node=data.<name>`) |
| `admin:visual.panel.value` | `visual.ftl` | `VisualPages.kt` | Selected screen value form (`?node=values.<name>`) |
| `admin:visual.panel.new-source` | `visual.ftl` | `VisualPages.kt` | "Add data source" form (`?node=data.__new__`) |
| `admin:visual.panel.new-value` | `visual.ftl` | `VisualPages.kt` | "Add screen value" form (`?node=values.__new__`) |
| `admin:visual.panel.sources` | `visual.ftl` | `VisualPages.kt` | Data sources list overview (`?node=data`) |
| `admin:visual.panel.values` | `visual.ftl` | `VisualPages.kt` | Screen values list overview (`?node=values`) |
| `admin:visual.panel.list` | `visual.ftl` | `VisualPages.kt` | Component list node overview (e.g. `components.2.empty`) |
| `admin:visual.group.<path>` | `_form.ftl` | `FormSchema.kt`, `FormRows.kt` | Generated `<details class="group">` section for a nested object, functional modifier section, or variant (e.g. `admin:visual.group.live`, `admin:visual.group.modifier.size`, `admin:visual.group.modifier.appearance`, `admin:visual.group.action`) |
| `admin:visual.values` | `visual.ftl` | `VisualPages.kt` | "Screen values" summary card on the Screen node |
| `admin:visual.sources` | `visual.ftl` | `VisualPages.kt` | "Data sources" summary card on the Screen node |
| `admin:visual.code` | `visual.ftl` | `ScreenPages.kt` | Code card (collapsible, closed by default): JSON code editor (CodeMirror: Format, Collapse/Expand all, Select/Copy block, path breadcrumb), Remote Compose tab, Save draft / Publish / Preview buttons |
| `admin:visual.history` | `visual.ftl` | `ScreenPages.kt` | Published revisions table with Roll back & Remove actions |

## Fallback raw JSON screen editor & revisions

| ID | Template | Handler | Description |
|---|---|---|---|
| `admin:screen.header` | `screen.ftl` | `ScreenPages.kt` | Raw JSON editor header (shown when stored JSON is invalid for visual editor) |
| `admin:screen.preview` | `screen.ftl` | `ScreenPages.kt` | QR code preview card in raw JSON editor |
| `admin:screen.history` | `screen.ftl` | `ScreenPages.kt` | Published revisions table in raw JSON editor |
| `admin:revision.header` | `revision.ftl` | `ScreenPages.kt` | Read-only revision viewer (`/admin/screens/{id}/revisions/{rev}`) |

## Custom components (`/admin/components`)

| ID | Template | Handler | Description |
|---|---|---|---|
| `admin:components.header` | `components.ftl` | `ComponentPages.kt` | Components page header |
| `admin:components.used` | `components.ftl` | `ComponentDefinitions.kt` (`componentUses`) | *Used on screens* section: components a screen's draft or live JSON uses, with a Screens column linking to them (thumbnails, delete menu) |
| `admin:components.unused` | `components.ftl` | `ComponentDefinitions.kt` (`componentUses`) | *Not used* section: components no screen uses |
| `admin:components.new` | `components.ftl` | `ComponentPages.kt` | "New component" creation form (`POST /admin/components`) |
| `admin:component.header` | `component.ftl` | `ComponentPages.kt` | Component JSON editor header (`/admin/components/{id}`) |
| `admin:component.preview` | `component.ftl` | `ComponentPages.kt` | Component phone preview card |
| `admin:component.usage` | `component.ftl` | `ComponentPages.kt` | "Use on a screen" JSON snippet card |
| `admin:component.history` | `component.ftl` | `ComponentPages.kt` | Component revision history table |
| `admin:component.ai` | `component.ftl` | `ComponentPages.kt`, `component-ai.js` | AI Assistant chat card in the component JSON editor |

## Component designer (`/admin/components/{id}/design`)

| ID | Template | Handler | Description |
|---|---|---|---|
| `admin:designer.header` | `designer.ftl` | `ComponentDesignRoutes.kt`, `designer.js` | Designer page header (`{id} Designer`) |
| `admin:designer.showParams` | `designer.ftl` | `designer.js` | *Show params* checkbox next to Layers: layers list their params, the canvas frames elements that use params (remembered in `localStorage`) |
| `admin:designer.layers` | `designer.ftl` | `designer.js` | Layers list and reorder/duplicate/delete buttons |
| `admin:designer.tabs` | `designer.ftl` | `designer.js` (`showPane`) | Design / Params tabs above the middle column (`#params` in the URL keeps Params on reload) |
| `admin:designer.size` | `designer.ftl` | `ComponentDefinitions.kt` (`SIZE_PRESETS`), `designer.js` (`renderSize`) | Design tab: Size presets + Design width, Height, Width: Fill / Wrap |
| `admin:designer.component` | `designer.ftl` | `designer.js` (`renderComponent`) | Params tab: component Title and Description |
| `admin:designer.params` | `designer.ftl` | `designer.js` (`renderComponent`) | Params heading with the usage pattern `{{params.name}}` and the params list: one card per param (name chip, Type, Default, Description, ✕), Add |
| `admin:designer.code` | `designer.ftl` | `designer.js` | Designer Code card (`details#code-card`, collapsed like the screen editor's, open state in `localStorage` `composecast.componentCodeOpen`, `#code` opens it): JSON in the shared CodeMirror editor (`_json_editor.ftl`) & compiled Remote Compose tabs |
| `admin:designer.ai` | `designer.ftl` | `ComponentDesignRoutes.kt`, `component-ai.js` | AI Assistant chat card in the component Designer (with inspiration image upload) |
| `admin:designer.history` | `designer.ftl` | `ComponentDesignRoutes.kt` | Component history table in the designer (pending Draft + Revert, published revisions, Roll back, Remove) |
| `admin:designer.properties` | `designer.ftl` | `designer.js` | Selected layer properties panel |
| `admin:designer.phone` | `designer.ftl` | `ComponentDesignRoutes.kt`, `designer.js` | "On the phone" live player render card |

## Templates (`/admin/templates`)

| ID | Template | Handler | Description |
|---|---|---|---|
| `admin:templates.header` | `templates.ftl` | `TemplatesPages.kt` | "Start from a template" page title |
| `admin:templates.applied` | `templates.ftl` | `TemplatesPages.kt` | Post-apply summary card with "Publish all" button |
| `admin:templates.card.<id>` | `templates.ftl` | `TemplatesPages.kt` | Individual bundled template card (e.g. `admin:templates.card.news`) |

## Users (`/admin/users`, admin only)

| ID | Template | Handler | Description |
|---|---|---|---|
| `admin:users.header` | `users.ftl` | `UsersPages.kt` | Users page title and role overview |
| `admin:users.list` | `users.ftl` | `UsersPages.kt` | Accounts table: email, role change, last login, reset password, remove |
| `admin:users.new` | `users.ftl` | `UsersPages.kt` | "Add user" form (email, role, temporary password with generator) |


## Apps (`/admin/apps`, landing page of `/admin`; T-091)

| ID | Template | Handler | Description |
|---|---|---|---|
| `admin:apps.header` | `apps.ftl` | `AppsPages.kt` | Apps list header |
| `admin:apps.new` | `apps.ftl` | `AppsPages.kt` | Create app form (slug with live validation, name, optional bundled template) |
| `admin:apps.liveLinks` | `apps.ftl` | `LiveLinks.kt` | Live links (create, switch, remove) and the browser password of `/play` (`POST /admin/live-links/password`) |

## Server settings (`/admin/server`; T-091)

Developer debug mode (shared across every app). The AI providers and AI lessons moved to Agents (owner 2026-12-20).

| ID | Template | Handler | Description |
|---|---|---|---|
| `admin:server.header` | `server.ftl` | `ServerPages.kt` | Server settings header |
| `admin:server.developer` | `server.ftl` | `ServerPages.kt` | Debug mode toggle (`admin.debugMode`, `POST /admin/server/debug`) |

## Agents (`/admin/agents`, server-wide, everyone reads; T-084, T-092; AI providers + lessons since 2026-12-20)

Server-wide AI: agent tokens (MCP), AI providers (server admins) and AI lessons. `/admin/apps/{slug}/agents` and `/admin/tokens` redirect here.

| ID | Template | Handler | Description |
|---|---|---|---|
| `admin:agents.header` | `agents.ftl` | `AgentsPages.kt` | Agents page title |
| `admin:agents.tokens` | `agents.ftl` | `AgentsPages.kt` | Agent tokens (MCP, T-084), server-wide; editors and admins only |
| `admin:agents.ai` | `agents.ftl` | `AgentsPages.kt` | AI Assistant provider (Ollama or OpenAI-compatible; `POST /admin/agents/ai`) |
| `admin:agents.ai-image` | `agents.ftl` | `AgentsPages.kt` | AI Image Generation provider |
| `admin:agents.lessons` | `agents.ftl` | `AgentsPages.kt` | AI lessons (T-080, server-wide): Approve/Delete for editors of any app and admins |
| `admin:agents.traces` | `agents.ftl` | `AgentsPages.kt`, `AiTraces.kt` | AI traces (T-095, last 50, newest first, metadata only) + "Test provider" canary probe (`POST /admin/agents/probe`, editors of any app and admins) |

## Navigation (`/admin/apps/{slug}/navigation`, everyone reads; T-086)

| ID | Template | Handler | Description |
|---|---|---|---|
| `admin:navigation.header` | `navigation.ftl` | `NavigationPages.kt` | Navigation page title: the app's bottom navigation bar, drawn natively by the app |
| `admin:navigation.tabs` | `navigation.ftl` | `NavigationPages.kt` | Up to 5 rows label / icon (catalog) / published screen; editors and admins save (`POST /admin/navigation`, published at once) |

## Settings (`/admin/settings`)

| ID | Template | Handler | Description |
|---|---|---|---|
| `admin:settings.header` | `settings.ftl` | `SettingsPages.kt` | Settings page title |
| `admin:settings.app` | `settings.ftl` | `SettingsPages.kt` | App name, applicationId, server URL fields |
| `admin:settings.brand` | `settings.ftl` | `SettingsPages.kt` | Brand color inputs (primary, secondary, background, surface, text, outline) |
| `admin:settings.brandDark` | `settings.ftl` | `SettingsPages.kt` | Optional dark-mode brand color overrides |
| `admin:settings.developer` | `settings.ftl` | `SettingsPages.kt` | Debug mode toggle (enables/hides AI reference ID copy buttons) |
