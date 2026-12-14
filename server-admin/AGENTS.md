# server-admin — AGENTS.md

The admin panel's web UI (T-007, [ADR 0012](../docs/decisions/0012-admin-ui-technology.md),
[ADR 0016](../docs/decisions/0016-admin-storage-sqlite.md)): Ktor routes under `/admin`,
Freemarker templates, accounts and sessions on top of `server-store`. Mounted by `server-app`
only in admin mode (`COMPOSECAST_MODE=admin`); files mode has no `/admin`.

## Files

| File | Purpose |
|---|---|
| `AdminPanel.kt` | `Application.adminPanel(auth, screens, settings, publishing, allowHttp, trustedProxyCidrs)`: installs FreeMarker, mounts `adminRoutes`; `/admin/login` (GET/POST), `/admin/logout` (POST), `/admin` → `/admin/screens`, `loggedIn {}` (route-scoped `RequireUser`), `page(title)` (base template model), `seeOther`, `SecurityHeaders` |
| `ScreenPages.kt` | A3: `GET /admin/screens` (id, title, status `live`/`draft`/`unpublished`, `home` badge + `Set as home` on live screens, last published), `POST /admin/screens` (create: id + title → unpublished draft), `POST /admin/screen-order` (repeated `id` = the list order from drag and drop on `screens.ftl`, saved as `SCREEN_ORDER`; `ordered()` sorts the list, screens not in it after by id; not under `/screens/{id}` because a screen may be called `order`), `POST …/{id}/home` (sets `HOME_SCREEN` for live screen), `GET /admin/screens/{id}` (editor: draft, else live), `POST /admin/screens/{id}` (save draft: valid only, stored canonical; 422 + problems otherwise), `POST /admin/screens/{id}/validate` (HTMX fragment); A4: `POST …/{id}/publish` (publishes the submitted textarea), `POST …/{id}/rollback` (form `revision`), `POST …/{id}/draft/revert` (discards pending draft of a published screen), `GET …/{id}/revisions/{revision}` (read-only old version); history table in the editor (with top Draft row + Revert when pending); T-045 B2: `POST …/{id}/preview` (the textarea → `publishing.preview` → QR of `<server>/connect?screen=__preview-…`, ADR 0027; `publicServerUrl()` = `server-app`'s `ConnectPage.serverUrl` rule, keep both equal) |
| `ScreenModel.kt` | T-056 split of `ScreenPages.kt`: helpers other pages share — `screenId` (path segment), `screenStatus`, `historyRows`, `ordered` (saved screen order), `publishOrProblem` |
| `SettingsPages.kt` | A5: `GET/POST /admin/settings` (multipart form: app name = brand name, applicationId, server URL, brand colors, AI Assistant & AI Image Generation config, debug mode toggle; POST admin-only; no logo, [ADR 0045](../docs/decisions/0045-no-logo-in-admin-settings.md)); `AppKeys` (`app.name`, `app.applicationId`, `app.serverUrl`, `ai.*`, `ai.image.*`, `admin.debugMode`) |
| `UsersPages.kt` | Admin-only user management (`/admin/users`, side menu item for admins): list accounts with role & last login, `POST /admin/users` (create with temporary password), `POST …/{id}/role`, `POST …/{id}/password` (revokes other sessions), `POST …/{id}/delete`; last admin cannot be demoted or deleted (`users.ftl`) |
| `FormSchema.kt` | T-029 C2 (ADR 0028): property forms from `SerialDescriptor`s (`Field.help`/`Field.input` override the key-based help and input type); T-049 `customFields(definition, componentIds)`: a `custom` use's form from the component's params — `Kind` (Text, Number, Toggle, Choice, Group, Variant, Dimension, JsonValue), `componentFields(type)`, `screenFields`, `componentLists`, `values` (JSON → form values, defaults written out), `parse` (form → JSON, path-named problems), `filledIn` |
| `FormRows.kt`, `FormHelp.kt` | Flat rows for `_form.ftl` (`formRows`; short field help `FIELD_HELP` in `FormHelp.kt`): flattens `modifier` into functional top-level sections (`Size & Constraints` + `Advanced sizing` progressive disclosure, `Spacing & Padding`, `Appearance`, `Behavior & Interaction` with inline `Action` variant, `Visibility & Animation`, `Semantics`) and places `collapsePriority` next to `collapsible` on `Row`/`Column` |
| `ScreenTree.kt` | Outline rows of a screen's JSON, node paths (`components.0.children.2`), `get`/`set`; `customId`/`displayType` (a `custom` node reads `custom (<id>)` in the tree and panel heading) |
| `VisualPages.kt` | Left column = `nav.tree` with two cards (owner 2026-12-06): the outline (`tree`) and *Custom components* (`customUses`: id, count, first use, edit link) + *On error* (`errorTree`, the `error` list rows; `treeRows` macro in `visual.ftl` draws both, one `.tree` root keeps collapse and drag and drop across them). `Editing(stored, json, custom)` (live custom components: a `custom` node's form from its params; another component picked → its required sample args), `GET/POST /admin/screens/{id}/visual?node=` (tree + form; save = whole screen checked, then `saveDraft`; `componentLink`: a selected live custom component links to its designer, or its JSON editor without a design), `POST …/visual/panel` (HTMX re-render, e.g. another action type; saves nothing), `POST …/visual/edit` (C3: `op` = add-after/add-inside/add-end/up/down/into-previous/out/duplicate/delete/wrap, `type`), `?node=` may be a list (`components.2.empty`), `formRows` (flat rows for `_form.ftl`), `HELP` texts |
| `VisualModel.kt`, `Editing.kt`, `UrlEncoding.kt` | T-056 split of `VisualPages.kt` (routes stay there): `visualModel(…)` = the `visual.ftl` model (tree rows, `customUses`, `errorTree`, `componentLink`, `collectVisibilityIds`, `panelUrl`); `Editing` = the screen being edited (draft else live) and its tree operations; `String.urlEncoded()` shared by every admin page |
| `ScreenAiPages.kt` | T-062, [ADR 0036](../docs/decisions/0036-ai-screen-authoring.md): `/admin/screens/{id}/visual/ai/chat` reuses `ComponentAiClient`, validates optional inspiration images (PNG/JPEG/WebP ≤ 5 MB), optional `newComponents` (validated via `checkComponent` and published when new), and optional `newImages` (generated via `ImageAiClient` into `MediaStore`, substituting `{{newImage.<key>}}` → `/media/<id>`), validates `custom` usages against existing + new components, merges + validates AI output, and saves a draft; `/ai/undo` restores only if the draft still matches and removes unused `createdComponents` & `createdImages`; `GET …/ai.js` serves the chat asset |
| `ScreenAiProposals.kt`, `ScreenAiTurn.kt` | T-056 split of `ScreenAiPages.kt` (routes, chat, apply, undo stay there): `ScreenProposal`/`NewImageSpec`, `validateScreenProposal`, `parseNewImages`/`generateScreenImages` (≤ `MAX_SCREEN_NEW_IMAGES`), `parseNewComponents`/`publishNewComponents`, `customUseProblems`, `usedCustomComponents`, `hasInvalidImage`; T-079: `ScreenAiTurn.kt` = one AI turn and the guarded undo without HTTP (`screenAiTurn` → `ScreenAiOutcome`, `undoScreenAiChange`), shared by the editor chat and the phone API |
| `MobileApi.kt`, `MobileChat.kt`, `ChatA2ui.kt` | T-079: `/admin/api/mobile` (JSON + bearer token) for the Preview app's authoring chat, mounted only with `AdminAiSupport.chatHistory`; routes, login and the bearer plugin in `MobileApi.kt`, turns/undo/publish/`chatState`/`modelHistory` in `MobileChat.kt`. Reference: [docs/mobile-api.md](../docs/mobile-api.md); `ChatA2ui.kt` = every agent turn as one A2UI v0.9 surface (text, `ScreenPreview`, suggestions, Undo/Publish) in the catalog `urn:composecast:a2ui:chat:v1`, built by the server, never the model (ADR 0048); `GET …/turns/{turn}/document` = a turn's screen as RC |
| `Palette.kt` | T-029 C3: `starters` (smallest valid component per type; a repeat gets the screen's first data source), `groups` (incl. "Dashboard": gauge, progress, chart, rating, sparkline, kpi, slider — T-047/T-018; "Controls": switch, checkbox, radioGroup, segmented — T-017), `containers`, structural edits on node paths: `add`, `delete`, `duplicate`, `move`, `intoPrevious`, `outOfParent`, `wrap` → `Result(screen, select)` |
| `Bindings.kt` | `rename` of a binding root in JSON strings (renaming a repeat's `as`) |
| `ApiProbe.kt` | T-031: server-side GET of an API for the visual editor's field picker: public hosts only (each redirect hop resolved + `HttpImageLoader.isPrivateAddress`), ≤ 2 MB (the screens' limit; TVMaze `/shows` is 373 KB), object/array JSON only, `{{secret.NAME}}` from env; `Result(status, contentType, millis, json, error)` |
| `TemplatesPages.kt` | T-030 ([ADR 0031](../docs/decisions/0031-app-bundle-format.md)): `GET /admin/templates` (bundled templates from `app-templates`), `POST /admin/templates/{t}` (prefix, "use its colors" → drafts via `withPrefix`; clashing ids → 422 with a prefix hint; colors only, name/font kept, via `publishBrand`), `POST /admin/templates/{t}/publish` (publishes the drafts, sets the template's home); `/admin` of an app without screens redirects here; `templates.ftl` |
| `DataFields.kt` | T-031 W3: the field picker's bindings at a node (`groups`: repeat alias items first, then each source, then params) from probed data |
| `PhonePreview.kt` | T-048 ([ADR 0032](../docs/decisions/0032-phone-preview-rendered-by-robolectric.md)) & T-069: `PhoneRenderer` (`png(document, dark)` + `renderWithLayout(document, dark)`), `HttpPhoneRenderer(baseUrl)` (`POST /render[?theme=dark][&format=json]`, degrades cleanly if server returns raw PNG), `CachingPhoneRenderer` (64 `PhoneRenderResult`s by theme + document SHA-256), `GET /admin/screens/{id}/phone.png[?theme=dark]`, `GET /admin/screens/{id}/phone-layout.json` (measured bounds of `PreviewLayoutTags`-stamped nodes for hover & click-to-select in `visual.ftl`), `GET /admin/screens/{id}/preview.rc` (compiled RC bytes for the optional Interactive Wasm preview toggle in `visual.ftl`); `page()` sets `phone` when configured |
| `PreviewLayoutTags.kt` | T-069: stamps every taggable component in a preview-only JSON copy with `__cc_node:<path>` in `modifier.semantics.description` (stripping `hidden`) so `preview-renderer` reports its bounds back for click-to-select |
| `DraftUndoHistory.kt` | T-070: thread-safe bounded per-screen undo/redo stack (last 20 `(json, node)` snapshots, LRU 128 screens) wired into `VisualPages` (`/visual/undo`, `/visual/redo`, autosave `X-Composecast-Can-Undo`/`Redo` headers), `ScreenPages` (JSON save + clear on publish/revert), and `ScreenAiPages` |
| `PreviewHighlight.kt` | `phone.png?node=<path>`: the selected component gets a 3 dp `#FF2D9B` border + 3 dp extra padding in the preview JSON only (RC paints borders under content; buttons/cards without padding keep their built-in one) |
| `PhonePreview.kt` (thumbnails) | `GET /admin/screens/{id}/thumb.png`: the same draft-else-live phone PNG scaled by the server to `THUMB_WIDTH` (180 px, halving steps + bilinear, `thumbnail()`), errors as the SVG message; `screens.ftl` shows it at 90 px (`loading="lazy"`) in a first column only when a renderer is configured (`phone`); `componentThumbnail()` cuts a component's phone PNG below the component (rows equal to the bottom left pixel, +1% margin) and scales it to `COMPONENT_THUMB_WIDTH` (360 px) for `GET /admin/components/{id}/thumb.png` (Components list, 180 CSS px); `GET /admin/templates/{template}/screens/{screen}/phone.png` and `thumb.png` (`TEMPLATE_THUMB_WIDTH`, 220 px) compile bundled templates offline with their fixtures and brand (`templateDocument`) for `templates.ftl` |
| `PhoneRenderer.kt`, `PhoneImages.kt` | T-056 split of `PhonePreview.kt` (routes stay there): `PhoneRenderer`, `PhoneLayout`/`RenderedLayoutNode`/`PhoneRenderResult`, `HttpPhoneRenderer`, `CachingPhoneRenderer`; images = `thumbnail`/`componentThumbnail`/`scaled`, `templateImagePlaceholder`, `placeholderSvg` |
| `templates/admin/_layout.ftl` (menu) | Logged-in pages: a top bar (name, account, log out; `debug` badge when debug mode is on) and a **side menu** (owner 2026-11-26, like Canva): icon with its label underneath, inline SVG icons, the current item from `page()`'s `section` (`section(path)` in `AdminPanel.kt`) as `aria-current="page"`; under 760 px it becomes a row under the top bar. Content scrolls sideways in `.shell-main`, the menu stays. `<@layout.uid "admin:…"/>` renders copyable AI reference ID buttons when `debugMode` is enabled ([docs/admin-ui-map.md](../docs/admin-ui-map.md)) |
| `Dates.kt` | Human-readable dates (owner 2026-11-26): `humanTime` ("just now", "5 minutes ago", "yesterday at 21:15", "3 days ago", "2 Nov", "14 Dec 2025"), `exactTime` ("26 Nov 2026, 18:57 UTC", the tooltip), `timeFields(prefix, instant)` → `<prefix>`, `<prefix>Exact`, `<prefix>Iso` for templates (`<time datetime title>`). Every page's publish times go through it |
| `templates/admin/screens.ftl` (grid) | The Screens list is a grid of rectangular cards (owner 2026-11-26): thumbnail left (with a renderer), title, id, status badges and "Published … by …" stacked right; the title's `::after` makes the whole card the link, the ⋯ menu sits above it |
| `QrCode.kt` | `QrCode.svg(text)`: inline SVG QR code (`io.nayuki:qrcodegen`, ECC medium); the only template value rendered with `?no_esc` (generated, no user text) |
| `ComponentAi.kt` | AI-assisted component chat (`POST /admin/components/{id}/ai/chat`, `GET /admin/components/component-ai.js`): Ollama (`/api/chat`) and OpenAI-compatible (`/chat/completions`) providers with optional base64 inspiration images; rich component schema prompt, server-side validation, valid suggestions auto-apply, latest message undo; reusable prompt-aware client for screen AI (T-062); configured in Settings (`ai.provider`, `ai.baseUrl`, `ai.model`, `ai.apiKey`) |
| `ImageAi.kt` | AI image generation (`POST /admin/media/generate`, `GET /admin/media/{id}`): standalone OpenAI-compatible config (`ai.image.*`); automatically uses `/chat/completions` with `modalities: ["image","text"]` for OpenRouter hosts and `/images/generations` for other OpenAI-compatible hosts; validates PNG/JPEG/WebP ≤ 5 MB, stores in `MediaStore` at `/media/{id}`; powers the Image/Icon panel in `visual.ftl` and `newImages` in `ScreenAiPages` |
| `ScreenAi.kt` | T-062: screen chat/undo request types and system prompt; lists existing custom components with their params, teaches the `design` schema for optional `newComponents`, and intentionally includes no data-source URLs, headers or credentials |
| `ComponentPages.kt` | T-049 ([ADR 0033](../docs/decisions/0033-custom-components-raw-rc-json.md)), mounted only with a `ComponentStore` (`adminPanel(components = …)`; nav link via `hasComponents`): `GET/POST /admin/components` (list in two sections, *Used on screens* with links to them and *Not used* — `componentUses(screens)` scans every screen's draft and live raw JSON for `{"type": "custom", "component": id}`, so an invalid screen still counts; create = starter draft), `GET/POST …/{id}` (JSON editor; save = `ComponentJson.check` + same id + `CustomComponents.check` with the live brand), `POST …/validate` (HTMX), `…/publish`, `…/rollback`, `…/draft/revert` (discards pending draft), `GET …/revisions/{revision}`, `POST …/revisions/{revision}/delete`, `…/delete` (unpublished: deleted; live: through publishing, refused while used), `GET …/phone.png` (with a phone renderer: `publishing.componentDocument`); `ComponentStoreKey` + `ApplicationCall.customComponents()` feed the visual palette's **My components** (`custom:<id>` → `Palette.customStarter` with required sample args); `components.ftl`, `component.ftl`, `designer.ftl` (all with History table) |
| `ComponentPages.kt` (designer) | T-057 ([ADR 0034](../docs/decisions/0034-component-designer.md)): create (the form asks only the id) → `starterDesign` on the first of `SIZE_PRESETS` (Full, 360×120 dp; the list also draws the designer's Size buttons; owner 2026-12-05: size is edited in the designer, not picked in the form) and redirect to `…/{id}/design`; only `start=json` creates a raw RC JSON starter; `GET …/{id}/design` (`designer.ftl`: definition + brand colors as `<script type="application/json">`, `</` escaped, `?no_esc`); `POST …/{id}/design` (JSON body = whole definition → same `check` → draft; answers `{saved, problems}`, 422 on problems); `GET /admin/components/designer.js` (resource `admin-assets/designer.js`; ids cannot contain `.`); the designer page has a **Code** panel under the artboard (JSON kept in sync both ways: artboard → JSON on every change, valid typed JSON → redrawn + saved; **Remote Compose** tab = the compiled `body` the save answer carries) |
| `ComponentDesignRoutes.kt`, `ComponentPreviewRoutes.kt`, `ComponentDefinitions.kt` | T-056 split of `ComponentPages.kt` (list, JSON editor, publish/history stay there): `componentDesignRoutes` = `GET/POST /design` + `POST /ai/chat` (`componentAiChat`, errors via `aiError`); `componentPreviewRoutes` = `phone.png` + `thumb.png` (ETag); definitions = `COMPONENT_ID`, `COMPONENT_NOTICES`, `starter`/`starterDesign`, `SizePreset`/`SIZE_PRESETS`, `brandColors`, `checkComponent`, `componentUses` |
| `resources/admin-assets/designer.js` | T-057: the designer, a vanilla JS island (no build, no library): SVG artboard in dp (`viewBox` = artboard), tools select/rect/ellipse/line/pen (Figma-like: click = corner, drag = smooth Bézier point, Alt breaks handles, `segment()` → `L`/`C`)/text/tap; **point editing** (`startEditing` → `parsePoints` (Q, `arcToCubics`) in artboard dp via `pathFrame`, `writeBack` live into the element's path box, `stopEditing` re-boxes unrotated paths; double-click detected by time and place in `onPointerDown`, because every pointer event redraws the svg), move/resize handles, layers, properties, color fields' picker offers *Params* (color params as `{{params.x}}`) and *Brand* (`BRAND_COLORS` as `{{brand.x}}`, swatches in the artboard's Light/Dark tone) via the shared picker's `tokenGroups`; params (a card each in `#component-params`: the name as a chip in a header bar, Type + Default side by side, Description; the one usage pattern `{{params.name}}` and the `admin:designer.params` debug ID sit next to the **Params** heading in `designer.ftl` — no per-param Usage field since the `{{ }}` param picker inserts them), undo/redo, shortcuts (V R O L P T A, Del, arrows, Ctrl+Z/D), debounced save (600 ms) + phone image refresh, SVG import (`normalizePath`: relative, H/V, S/T, packed arc flags → absolute `M L C Q A Z`, moved by the viewBox origin). the canvas is drawn as a checkerboard (`canvas-checker` pattern, 8 px squares at any zoom; Light/Dark only change its tone) — no white sheet, the component has no background of its own; `normalize` adds no `cornerRadius`; **Design / Params tabs** above the middle column (`showPane`; `#params` in the URL keeps the tab, `#ai` switches to Design): Design = size presets (`SIZE_PRESETS`) + `renderSize` (Design width, Height — "design" only where the phone may differ, **Width: Fill / Wrap** — `widthMode`, fill is not written; Wrap disables the anchor select in Properties; presets set only width and height — no "Width on screen": the screen gives the component its width (screen, grid cell), an old `fillWidth` < 1 still works and the readout names it; no component-wide corners field: rounded corners belong to a rect's `radius`, an old `cornerRadius` stays editable in Code), tools, artboard, AI chat (`data-pane=design`); Params = the Component card (`renderComponent`: title, description, params); Layers, Properties, phone, Publish, Code and History show in both. Code card under the artboard: `details#code-card` (collapsed by default, remembered) with the shared CodeMirror JSON editor (`data-code="json"`; `renderCode` never overwrites it while focus is inside `#code-json-pane`, `focusout` redraws). `window.composeCastDesigner` = `{definition(), importSvg(text)}` for the console and headless checks. Its preview mirrors `ComponentDesign.toBody` (path gradients in the path's own box): change both together |
| `resources/admin-assets/screen-ai.js` | T-062: screen AI chat in the visual editor with inspiration image upload/paste (PNG/JPEG/WebP ≤ 5 MB); persists chat/undo state in `sessionStorage` across the server-rendered page refresh (stripping base64 payloads from persisted history and falling back on quota overflow), posts only user messages and the expected screen to the authenticated admin routes |
| `ScreenPublishing.kt` | `ScreenPublishing` (publish, rollback, publishBrand, preview(json, owner) + updatePreview + stopPreviews — T-032, ADR 0030: one live preview per user and screen, every draft save updates it, logout stops it; `document(json)` → RC bytes for the phone frame, T-048; T-049 `publishComponent`/`rollbackComponent`/`deleteComponent`/`componentDocument` with defaults that refuse; implemented by `server-app`, which owns `LiveScreens`), `PublishException` (nothing changed) |
| `AdminAuth.kt` | Accounts and sessions: `bootstrapAdmin`, `createUser`, `login` → token, `user(token)`, `logout`; bcrypt (`at.favre.lib:bcrypt`) |
| `Role.kt` | `Role` (`viewer` < `editor` < `admin`, `canEdit`), `AdminUser` |
| `resources/admin-assets/vendor/` | Vendored HTMX 2.0.11 and CodeMirror 5.65.21 (same paths as on unpkg, + `LICENSE`), served at `/admin/assets/vendor/**` (`staticResources`, public, immutable cache); bytes must match the templates' `integrity` hashes (`AdminVendorAssetsTest`). Upgrade steps in ADR 0046 |
| `resources/templates/admin/*.ftl` | `_layout.ftl` (`<@layout.page title user role htmx>`: page, header with nav + logout and the compose-cast logo (`logo`, `brandIcon` macros), inline CSS light/dark in the „granat + piasek" language (ADR 0043): accent `--accent` is granat `#23405e` / `#7ba3cc` (not the logo teal), text on it `--on-accent`, never hard-code `#fff` on the accent, mono for data/headings/badges/labels, hairline borders + radii ≤ 6 px, HTMX 2.0.11 with SRI), `login.ftl`, `screens.ftl`, `screen.ftl` (editor + history), `revision.ftl`, `settings.ftl`, `_fields.ftl` (field picker fragment), `_lists.ftl` (a repeat's Items options, `GET …/visual/lists`), `visual.ftl` + `_form.ftl` (visual editor; groups are `<details>`, closed unless filled; tree levels collapsible client-side, state in `localStorage`), `_problems.ftl` (validation result; also the HTMX fragment), `_json_editor.ftl` (`<@layout.jsonEditor/>`: CodeMirror 5 over `textarea[data-code=json]`, ADR 0037) |

## Rules for new routes (A3–A5)

- Put every page/action inside `loggedIn { }` in `adminRoutes`; read the user with `call.adminUser`.
  The role policy is central: **any** non-GET/HEAD/OPTIONS method there is 403 for a `viewer`, 401
  without a session (GET redirects to the login page). `AdminPanelTest` walks the routing tree and
  checks every mutating route, so a new route is covered without a new test.
- Admin-only actions (users, settings) check `call.adminUser.role == Role.ADMIN` themselves.
- Templates: `${…}` is HTML-escaped everywhere (`outputFormat = HTMLOutputFormat`); never use `?no_esc`
  on user data; use `?url` in URLs. HTMX 2.0.11 vendored with an `integrity` hash (ADR 0012, 0046) — load it only on pages that need it (`htmx=true`); no npm.
- POST handlers answer with 303 (`seeOther`) so reloads don't resubmit.

## Decisions

- **No CDN at runtime** ([ADR 0046](../docs/decisions/0046-vendored-admin-assets.md)): third-party
  scripts/styles are vendored under `admin-assets/vendor/`; the CSP names no external host. Only
  `RcPlayerProxy.kt` (interactive Wasm preview, ~23 MB) fetches from unpkg, on the server, cached.
  Playwright `panel works with the internet cut off` guards it. Inline JS + `'unsafe-inline'` remain (T-078).
- **Sessions:** the cookie `composecast_admin` holds a random 256-bit token; the `sessions` table
  stores its SHA-256 (a copied database logs nobody in). TTL 7 days, not sliding; logout deletes the
  row; expired rows are deleted on lookup.
- **Cookie:** `Path=/admin; HttpOnly; SameSite=Strict; Secure`. `SameSite=Strict` is the CSRF
  protection (no cross-site request carries the cookie); no CSRF tokens. `Secure` unless
  `COMPOSECAST_ADMIN_ALLOW_HTTP=true`: over plain HTTP from a non-localhost host the login page
  says HTTPS is needed instead of failing silently (`X-Forwarded-Proto: https` from Caddy counts).
- **Passwords:** bcrypt cost 12 (tests: 4), 12 characters minimum, at most 71 UTF-8 bytes (the
  library throws above; `login` treats longer as wrong). Unknown emails are checked against a dummy
  hash (same timing). Emails are trimmed + lowercased. Login errors never say which part was wrong.
- **First admin:** `COMPOSECAST_ADMIN_EMAIL` / `_PASSWORD` when `users` is empty (`server-app`
  fails to start without them then); ignored once any account exists. More users: `createUser`
  (UI/CLI later; deleting users is out of scope for the MVP).
- Security headers on every `/admin` response: `Cache-Control: no-store`, `X-Frame-Options: DENY`,
  `X-Content-Type-Options: nosniff`, `Referrer-Policy: same-origin`. Exception (owner 2026-12-08):
  rendered `…/thumb.png` previews get `ETag` (SHA-256 of compiled document + theme + variant,
  `previewEtag`) + `private, no-cache`, and `If-None-Match` hits answer 304 before the renderer runs
  (`PreviewCache.kt`: `notModified` / `respondPreviewPng`); error placeholders never get a tag and stay `no-store`.
  List pages put the thumbnail URL in `data-base-src` (no `src`): the theme script sets the one
  `?theme=` URL, so each thumbnail is requested once, not twice.
- **Screens (A3):** validation = `ScreenJson.check` (the same `problems()` as file loading, each with
  its JSON path) + the id must stay the URL's id. Invalid edits are never saved (422, the text stays
  in the textarea); valid ones are stored re-encoded (`ScreenJson.encode`), so the editor shows
  formatted JSON after saving. New ids: `[a-z0-9][a-z0-9_-]{0,63}`. Saving a draft never touches
  `live_json`, so apps are unaffected until A4's publish. Viewers get a read-only editor without HTMX.
- **Publish (A4):** the "Publish" button submits the textarea (`formaction`), so exactly what is
  shown goes live (and the draft is cleared); it is checked like a draft first. Building the whole
  registry is `server-app`'s job (`AdminScreens.publish`): build with the change → write → swap,
  under one lock; any failure (unset `{{secret.X}}`, …) is a `PublishException` and changes
  nothing. Rollback keeps a pending draft. Editors may publish (roles: ADR 0016).
- **Settings (A5):** one "App name" field is both `BrandConfig.name` (`/brand`) and `app.name`.
  Validation names the field (`BrandConfig.problems()` from `protocol`, applicationId = the Gradle
  plugin's rule, server URL http/https with a host;
  no logo, ADR 0045). The brand goes live through `publishBrand` (server-app rebuilds every
  screen first; failure = nothing saved); app keys are written only after that. No draft for
  settings: saving is publishing. Without an imported brand the form shows the renderer's defaults.
- **Preview (T-045 B2, ADR 0027):** saves nothing; the QR and an "open on this phone" link go
  to `/connect?screen=…`; the server URL comes from `X-Forwarded-Proto` + `Host` (fallback: the
  request's host/port, e.g. the test engine sends no `Host`).
- **Phone frame (T-048):** only with `adminPanel(phoneRenderer = …)` (server-app: `COMPOSECAST_PREVIEW_RENDERER_URL`);
  shows the *saved* draft (every edit is a full form submit + redirect, so the image reloads with
  the page; no HTMX). A static first viewport, no app bar; the QR preview stays for real devices.
- **Visual editor, palette, field picker:** how they work and why —
  [docs/admin-editor.md](../docs/admin-editor.md) (read it before changing `FormSchema`, `Palette`,
  `VisualPages`, `ApiProbe`, `DataFields`).
- **Phone API (T-079):** bearer token = the panel's session token; same login and HTTPS rules; viewers refused at login; history on the server; A2UI built by the server. Endpoints, JSON and why: [docs/mobile-api.md](../docs/mobile-api.md).
- Login rate limiting: `LoginRateLimiter` is bounded in memory; `ClientIpResolver` trusts
  `X-Forwarded-For` only when the socket peer matches `COMPOSECAST_TRUSTED_PROXY_CIDRS`.
  Unset the variable when there is no trusted reverse proxy. Self-service password change is not yet implemented.

Ktor 3.6.1 facts (sources jar, 2026-11-23): `Sessions` is route-scoped (installed on `/admin` only),
`FreeMarker` is application-scoped (FreeMarker 2.3.35; `?url` throws unless `urlEscapingCharset`
is set); a response sent in a route-scoped plugin's
`onCall` skips the route handler (`RoutingNode` checks `isHandled`); `Secure` cookies are sent over
HTTP without error; `RoutingNode.getAllRoutes()` lists endpoints.

## Dependencies

`:protocol` (`ScreenJson`), `:server-store` (users, sessions, screens), `:sdk-server` (only `HttpImageLoader.isPrivateAddress` for the probe); Ktor core, sessions, freemarker; bcrypt. Versions in
`gradle/libs.versions.toml`. Never depends on `server-app` (R10).

## Tests

`AdminTestHost` (temp database + routes on the Ktor test host, `loginAs(role)`, fake `publishing`
and `apiResponses` for the probe). One test class per page/engine; the catalogue and the
acceptance tests (`BuildFromEmptyTest`, TVMaze wizard) are in [docs/admin-editor.md](../docs/admin-editor.md#tests).

```bash
./gradlew :server-admin:test
./gradlew :server-admin:playwrightInstall   # once per machine (downloads Chromium, no Node/npm)
./gradlew :server-admin:playwrightTest      # real-browser E2E smoke tests (-PplaywrightHeaded=true to watch)
./scripts/admin-screenshots.sh             # README screenshots → docs/images/admin/ (real server + preview-renderer; look at them)
```

Browser E2E tests (`playwright/AdminPlaywrightHarness.kt`, `playwright/AdminPanelPlaywrightTest.kt`)
boot `/admin` on an ephemeral Netty port and drive real Chromium via `com.microsoft.playwright:playwright`
(pure Kotlin/Gradle, ADR 0012). Run `./gradlew :server-admin:playwrightTest` whenever touching
templates (`.ftl`), HTMX fragments, `designer.js`, `component-ai.js`, or admin routes.

Looking at a page without a browser tool: headless Chrome screenshots — [docs/admin-editor.md](../docs/admin-editor.md#looking-at-a-page).
