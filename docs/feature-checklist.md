# Feature checklist

Inventory of what compose-cast can do (`[x]`) and the backlog of ideas (`[ ]`), grouped by the
historical stages (Etap 0–12). **This is not the plan:** order and priorities live in
[specs/roadmap.md](../specs/roadmap.md), the work itself in the [task queue](tasks/README.md).
Tick a box when its task is done (Definition of Done in `AGENTS.md`); open items in a finished
(✅) or active (⏳) Etap name their task (checked by `scripts/check-docs.sh`).

### Etap 0 — Technical Spike ✅
- [x] Verify `remote-creation-jvm` works on plain JVM
- [x] Generate and serve Remote Compose binary documents
- [x] Play `.rc` documents in Android with `RemoteComposePlayer`

### Etap 1 — Repository, CI, Tests & Docs ✅
- [x] Gradle multi-module structure; current toolchain (AGP 9.5, Gradle 9.6, Kotlin 2.4, Compose BOM)
- [x] GitHub Actions CI: build, lint, screenshot verification, docs check
- [x] Screenshot tests server → player (`compat-tests`), images in this README
- [x] Agent documentation: index `AGENTS.md`, ADRs, Remote Compose knowledge base, history
- [x] Showcase gallery on the demo `main` + RC capability matrix (Demonstrated column, check-docs enforced) — T-066
- [x] ktlint (Spotless, rules in `.editorconfig`, checked by `verify.sh`) + CI badge

### Etap 2 — Foundations ✅
- [x] Remote Compose alpha20 → alpha23 (units revised, [ADR 0004](decisions/0004-units-dp-and-sp.md))
- [x] Remote Compose alpha23 → alpha25 (DSL migration, behavior unchanged; [remote-compose.md](remote-compose.md))
- [x] Remote Compose alpha25 → alpha26 + rc-players 4.7.0 → 4.16.0 (no code change; legacy measure default kept; [remote-compose.md](remote-compose.md))
- [x] Typed actions with parameters (`navigate` with params, `open_url`, `reload`, `track`) — T-001
- [x] **Serializable screen model** (JSON) — one model for the DSL, JSON files, scripts and the admin panel — T-002 ([ADR 0015](decisions/0015-screen-model-is-the-product.md))
- [x] **Per-request rendering** with parameters (`dynamicScreen`, `/screens/movie?id=42`); static
  screens pre-rendered and validated at start — T-003
- [x] `ETag` / `If-None-Match` (`304`), in-memory revalidation cache in the Android SDK — T-003
- [x] Screen documents and JSON compressed with gzip for clients that accept it — T-102
- [x] `GET /version` names the release the server runs — T-104

### Etap 3 — iOS spike: dropped
Android only ([ADR 0022](decisions/0022-android-only.md), owner 2026-11-16).

### Etap 4 — Data sources (APIs) — [ADR 0008](decisions/0008-server-side-data-sources.md)
- [x] HTTP data sources: URL templates with route/query params, secrets from env — T-006
- [x] Bind JSON fields to components (`{{weather.current.temperature}}`); repeat over arrays — T-006
- [x] Loading / error / empty states; per-source timeouts and caching — T-006
- [x] Lookups by more than one value (`append:` with path arguments, day/night icons) — T-041

### Etap 5 — Components for real apps
- [x] Text, Image, Button, Spacer, Expandable (local state PoC — T-008)
- [x] Row, Column, Box; size, weight, alignment, padding, background, border, rounded clip, click on anything — T-012
- [x] Text color/weight/align/lines/ellipsis/marquee; Icon, Divider, Card, button variants — T-013
- [x] Button `variant: expressive`: pill → rounded square while pressed, no ripple (2026-12-18)
- [x] `buttonGroup`: buttons sharing the width, the pressed one grows and pushes its neighbors aside, after Wear `RemoteButtonGroup` (2026-12-18)
- [x] `stepper` (minus/plus around a screen value, clamped, no round-trip) and `segments` on `gauge`/`progress`, after Wear `remote-material3` (2026-12-18)
- [x] Image sizing (aspect, crop, rounded) — T-013
- [ ] Large/many images loaded by the SDK as named bitmaps — T-027
- [x] Horizontal gallery, Flow (chips), grids, scroll on any container — T-014; lists from data — T-006
- [x] Adaptive layouts: FitBox, collapsible rows/columns, min/max sizes — T-015
- [x] Accessibility: content descriptions, roles — T-016
- [x] Canvas: progress bar, bar/area charts, rating, gradient backgrounds — T-018 (ring = `gauge`, line = `sparkline`, T-047)
- [x] Components list with each component's image (cut from the phone preview); designer shows the JSON and the compiled RC JSON under the artboard — T-057
- [x] Components list split into *Used on screens* (links to the screens) and *Not used* (owner 2026-12-06)
- [x] Screens list with a small phone image per screen (the preview renderer, scaled by the server) — T-048 follow-up
- [x] Component designer: draw custom components on an artboard (shapes, gradients, SVG icon import, texts, tap areas, anchors), compiled to RC JSON — T-057 ([ADR 0034](decisions/0034-component-designer.md))
- [x] Designer tabs: **Design** (size presets + exact size, tools, canvas, AI assistant) and **Params** (component title, description, params with name and copyable `{{params.<name>}}` usage) — owner 2026-12-05
- [x] New components start on a default canvas (Full, 360×120 dp); the designer's size row is the canvas (presets + width, height); the screen decides the width on screen (grid cell, screen width) — owner 2026-12-05
- [x] Designed component width: **Fill** (its place, elements follow anchors) or **Wrap** (exactly the design width) — owner 2026-12-05
- [ ] Designer: height that keeps proportions or fills the parent (needs RC research first) — owner 2026-12-05
- [ ] Designer: selecting a layer highlights the params it uses in the Params tab (like a selected layer is framed on the canvas) — owner 2026-12-05
- [x] Custom components written in raw RC JSON (any shape, gradient, vector icon), reused by name, edited in the admin — T-049 ([ADR 0033](decisions/0033-custom-components-raw-rc-json.md))
- [x] Dashboard components on canvas: `gauge`, `sparkline`, `kpi` — T-047 step 1
- [x] `carousel`: pages swiped with a finger that stop exactly on a page, with dots; full width or with the next page peeking in — T-106 ([ADR 0071](decisions/0071-carousel-that-rests-on-pages.md)); not yet tried on a device
- [x] `modifier.tilt`: components that follow the tilt of the phone, as layers at different depths or a card that turns — T-107 ([ADR 0072](decisions/0072-tilt-follows-the-phone.md)); not yet tried on a device
- [x] `modifier.sound` (click, pop, success, error) and `modifier.particles` (confetti) after a tap — T-108 ([ADR 0073](decisions/0073-sounds-and-particles-answer-a-gesture.md)); not yet tried on a device
- [x] `include`: one screen as a part of others, with params and data of its own — T-109 ([ADR 0074](decisions/0074-include-a-screen-in-other-screens.md))
- [x] 3D models from `.glb` files (`model3d`): turned with a finger or by a value, drawn by the player without a 3D library — T-105 ([ADR 0070](decisions/0070-3d-models-from-glb-files.md))
- [x] Live screens, server: opt-in `live`, `/screens/{id}/live` WebSocket with RC data-update documents (ADR 0029) — T-047 step 2
- [x] Live screens in the app: `sdk-android` keeps the socket open while the screen is shown, data updates in place — T-047 step 3
- [x] Ripple on touch down for every action (`ripple()`; still misplaced on alpha26, the fix needs the opt-in compositional measure — remote-compose.md behavior 27)
- [x] Long-press, double-tap, haptics; alpha/scale/rotation/offset/z-order — T-019 ([ADR 0055](decisions/0055-gestures-haptics-and-effects.md))
- [x] Ripple opt-out per component (`modifier.ripple: false`) — T-019
- [x] Tabs / bottom navigation defined by the server (app structure, not only screens) — T-086, in the no-code apps and the Preview app T-087
- [x] Brand surface/text/outline colors for component defaults (`brand.json`) — T-040

### Etap 6 — Distribution: server on a VPS, apps in their own repositories

> Every real app lives in its own repository ([ADR 0017](decisions/0017-apps-in-own-repositories.md)):
> server from the published image, the Android app configured from `app-template`. The external
> weather app was Milestone 1 until 2026-12-06; it is no longer a milestone
> ([ADR 0038](decisions/0038-weather-app-not-a-milestone.md)).

- [x] Image fetches never reach private/loopback addresses (SSRF) — T-026
- [x] Example weather app on [Open-Meteo](https://open-meteo.com) (no API key): current conditions,
  hourly/daily forecast, city list — screens as JSON, data via data sources — built as a separate
  example repository using the published compose-cast artifacts (`v0.1.0`, 2026-11-23); not a milestone any more (ADR 0038)
- [ ] Server install like [Immich](https://immich.app/docs/install/docker-compose): `docker-compose.yml`
  + `example.env` from GitHub Releases, image on GHCR (amd64 + arm64), optional HTTPS (Caddy) — T-023
  ([ADR 0018](decisions/0018-distribution-like-immich.md)); files and workflow done, ticked
  after the first GitHub Release is installed on a VPS (release `v0.1.0` published 2026-11-23, image public)
- [x] Android app without Kotlin: `sdk-android`, `app-shell` and the `io.composecast.app` Gradle
  plugin on a self-hosted Maven repository (Reposilite, [ADR 0019](decisions/0019-self-hosted-maven-reposilite.md)) — T-024;
  `0.1.0` on `maven.jarka.club` (2026-11-23)
- [x] Server serves JSON screens from a directory (`COMPOSECAST_DATA_DIR`, `PORT`), request logging
- [x] Backend in one command: Docker image (amd64 + arm64) + `docker-compose.yml`, screens on a
  volume, secrets in `.env`, healthcheck — T-009
- [x] RAM/latency measured with per-request rendering (README → Performance) — T-025 (2026-11-18)

### Etap 7 — App shells & SDKs
- [x] Android SDK: `RemoteComposePlayer` in `AndroidView`, Ktor fetch, loading/error, action router
- [x] Android SDK for external apps, core: explicit API + KDoc, custom request headers (auth),
  `ComposeCastError`, `Closeable` + `rememberComposeCastClient`, R8 consumer rules — T-058
- [x] Android SDK high-level composables without Material: `ComposeCastView` (one screen, loading/error
  slots, live), `ComposeCastFlow` + `ComposeCastNavigator` (saved back stack, Back, action routing) — T-059
- [x] `app-shell` dogfoods the SDK: the zero-code apps run on `ComposeCastFlow` (no private copies) — T-060
- [x] External SDK consumer sample + CI verification (debug + release R8) + developer guide — T-061
- [x] `X-Composecast-Player-Version` carries the built-with RC version (signal for T-021's gate) — T-072
- [x] `app-template` configured by one `compose-cast.properties` (name, `applicationId`, server URL,
  frame colors, icon; release = https only) — T-011
- [ ] Navigation/tabs from the server, deep links
- [ ] Disk cache, offline last-known screen — T-028; prefetch; analytics hooks (actions, visibility)
- [ ] Locale: `Accept-Language` → `RenderContext`, localized screen texts
- [ ] Brand tokens → document colors (surface/text/outline done — T-040); light/dark via RC themed colors; native frame theming
- [x] **Version negotiation** (T-004, [ADR 0021](decisions/0021-version-negotiation.md)): client reports the RC document API level;
  server renders for it or answers `426` "update required" (minimum level 8)

### Etap 8 — Admin panel MVP

> **Deployment model:** a user buys a VPS, deploys compose-cast, configures their app in the admin
> panel, and publishes a branded Android app to Google Play. One server = one product.

- [ ] Ktor-served web UI; SQLite storage (Exposed) — one row per screen (canonical screen JSON),
  draft/live status, full history; `<id>.json` import/export ([ADR 0016](decisions/0016-admin-storage-sqlite.md)) — done except export (T-007 A1–A4)
- [x] User accounts (email + bcrypt password), roles: `admin` / `editor` / `viewer`; session cookie;
  first admin from `COMPOSECAST_ADMIN_EMAIL`/`_PASSWORD` env vars (no shared `ADMIN_PASSWORD`)
- [x] MVP: JSON editor with live validation, preview, publish, history — T-007, T-045
- [x] Visual editor for non-developers: component palette, schema-driven property forms — T-029 (data source form: T-031)
- [x] Data source wizard: paste an API URL → list + detail screens, field picker — T-031
- [x] App templates (News, Shop, Events, Weather, Blank): a working app in one click, as drafts — T-030 (ADR 0031)
- [x] Live preview on a phone, refreshed on every saved edit (same WebSocket as live screens, ADR 0029/0030) — T-032
- [x] Selected component framed on the phone preview (preview only, never saved)
- [x] Collapsible component tree in the visual editor (per level, Alt+click = whole subtree, Collapse/Expand all; remembered per screen in the browser)
- [x] Screens list reordered by drag and drop (admin display order)
- [x] Screen padding as a screen field (Screen form), default 0: documents reach the edges
- [x] JSON code editor (CodeMirror 5, ADR 0037): bracket matching, folding, search, Format, Select/Copy block, path breadcrumb ↔ tree
- [x] Works on a server without internet: HTMX + CodeMirror vendored in the jar, no CDN in the CSP — T-063 ([ADR 0046](decisions/0046-vendored-admin-assets.md)); strict `script-src` without `unsafe-inline` — T-078 (later)
- [x] AI screen assistant (optional, configured provider): describe a screen → validated layout draft in the visual editor; preserves data-source configuration — T-062 ([ADR 0036](decisions/0036-ai-screen-authoring.md))
- [x] Create screens from the phone (T-079, ADR 0047/0048): the Preview app's chat icon → sign in → chat with the screen AI; every agent turn is an A2UI surface with its own version of the screen as a Remote Compose document; suggestions, Undo, Publish (`app-authoring`, Maestro `authoring.yaml`)
- [x] The screen AI learns from its fixed mistakes (T-080, ADR 0050): "Fix errors" on a refused turn; after the fix a proposed lesson (+ protocol change suggestion) that the author approves in the chat or Settings → AI lessons; ≤ 20 approved in every screen prompt, least used replaced, uses/repeats counted
- [x] AI chat observability: per-turn traces and a provider probe (T-095): `ai_turn_traces` (migration v10; sizes, statuses, latency, short details — never message bodies or provider payloads) recorded by both editor chat and phone chat; `/admin/agents` AI traces table + "Test provider" canary probe (`__probe__`); MCP `get_ai_traces` and `ai_probe`
- [x] Navigation in the AI chat (T-082, ADR 0051): the AI knows the app's screens, asks which one a tap opens (chips + "New empty screen" + name), creates the new one empty for its own chat; undo removes it; links to unknown screens refused
- [x] An inspiration photo in the phone chat (T-083, ADR 0052): system photo picker, shrunk to 1280 px, kept with its message (shown above the bubble), only the newest image sent to the model
- [x] MCP tools for agents (T-084, ADR 0060): Admin → **Agents** creates personal tokens (role ≤ own, expiry, shown once with `claude mcp add`, revoke); `/admin/api/mcp` offers `get_format`, `list_screens`, `get_screen`, `list_components`, `get_brand`, `validate_screen`, `render_preview` (phone PNG), `save_draft`, `phone_preview_link`, `publish`, `get_navigation`, `set_navigation`; data sources stay on the server ([guide](guides/mcp-agents.md))
- [x] MCP builds whole apps (T-094, ADR 0063): `create_app` (server admin token), `set_brand`, `set_home_screen`, `delete_screen`, `get_component` / `save_component` / `publish_component`, `list_media` / `add_media` / `copy_media`
- [x] Live links: `/{alias}` shows an app a server admin can switch at any time; `/updates` tells open apps about switches and publishes (T-097, ADR 0065)
- [x] `/play`: an app in the browser on the community Wasm player (T-098, ADR 0066)
- [x] One optional password for every app of the server, in the Preview app and `/play`, set in Live links (T-100, T-101, ADR 0069)
- [x] `event` actions go to a webhook per app, which may answer with the next action (T-099, ADR 0067)
- [x] Phone authoring API (server side of T-079): `/admin/api/mobile` login with a bearer token (editors), screens, AI chat with server-side history, A2UI controls (suggestions, Undo, Publish), guarded undo, explicit publish — the Preview app's chat UI is T-079 step 3
- [ ] AI suggestions to restyle the app brand and propose a `BrandConfig` palette — remaining T-033
- [x] Preview on a device: temporary `__preview-…` screen + QR code ([ADR 0013](decisions/0013-admin-preview.md), [0027](decisions/0027-draft-preview-ids.md)) in the generic Preview app (T-045);
  in-browser RC player later, if one matures
- [x] Phone frame in the editor without a device: the real player under Robolectric draws each saved draft (optional `preview-renderer` service, [ADR 0032](decisions/0032-phone-preview-rendered-by-robolectric.md)) — T-048
- [ ] Publish (screen goes live); change history per screen (who published, when); one-click rollback
- [ ] **App Settings page:** app name, `applicationId`, server URL, `BrandConfig` (primary colour,
  background colour; logo upload removed — developers set the icon in their app, ADR 0045)

### Etap 9 — White-label app export + TV shows milestone (deferred / dropped by [ADR 0040](decisions/0040-developers-first-and-remote-compose-showcase.md))

> **App export:** user fills in App Settings, clicks “Export Android project”. The server
> generates a configured ZIP of `app-template` (server URL, app name, applicationId, frame colors,
> launcher icon from the uploaded logo — screen colors come from the server's `BrandConfig`). User unzips, builds in Android Studio, submits to
> Google Play. **No APK is generated server-side** — only a ready-to-build Gradle project.

- [ ] Export writes `compose-cast.properties` + icon from App Settings — T-010 (SDK comes from Reposilite, ADR 0019)
- [x] HTTPS for the VPS: reverse proxy with automatic certificates in `docker-compose.yml` (store builds are https-only) — Caddy profile, T-023
- [ ] Admin panel “Export project” endpoint: generates a ZIP of the configured template
- [ ] Prerequisites: SDK-loaded images (T-027), text input for search (T-021)
- [ ] TV shows app on [TVMaze](https://www.tvmaze.com/api) (no API key): search results, show
  detail, episodes — built **only** in the admin panel; exported as a branded app
- [ ] Screenshots of the TV shows app in this README

### Etap 10 — Interactivity (DivKit core)
- [x] Local state PoC in procedural RC API (`StateLayout` + `setValue` on tap: `Component.Expandable`) — T-008
- [ ] Host → document variables (RC named variables); general local state (`StateLayout`): toggles, tabs — T-017
- [x] Device-side values: live clock, countdown, formatted numbers, light/dark colors, conditions — T-020 (ADR 0054)
- [x] Plural forms for counts (`plurals` and the `plural` filter, also for on-device values) — T-103 ([ADR 0075](decisions/0075-plural-forms-picked-on-the-device.md)); not yet tried on a device
- [ ] Forms: fields, validation, submit to API/webhook/database — T-034
- [x] Native toolbar per screen and one bottom navigation bar per app, driven by the server and drawn by the app (not in the RC document): `toolbar`, `bottomBar`, `GET /navigation`, admin **Navigation**, icon catalog, `ComposeCastTabs` — T-086 (ADR 0061); drawn by `app-shell` (no-code apps, Preview app), toolbar optional per screen (`hidden`) — T-087; shown in the admin phone preview — T-088
- [x] Lists of on-device data (host lists + `repeat`, `showIf.host`, `setList`; nothing sent to the server; address book demo with PL/FR/NL shipping-address forms) — T-085 (ADR 0057; ≤ 200 rows per document)
- [ ] App user accounts via Supabase (login, per-user data with RLS) — T-035
- [x] Text input / search (RC `TextInputLayout` since alpha25, `textField` + `{{inputs.<name>}}` + player-version gate; native views via `CustomComponent` deferred per ADR 0040/0056) — T-021; expressions (conditional visibility, computed text) — T-017, T-020
- [ ] Templates (reusable parts: done, `include`, T-109): RC macros / nested documents / DEFLATE `compress()` to shrink documents — T-022
- [ ] Swipe to dismiss, compass, 3D primitives and mesh expressions — T-022

### Etap 11 — Release 0.1.0-alpha
- [ ] Docs: quick start, components reference, data sources, action protocol, compatibility policy
- [ ] Publish the Android SDK and plugin (Reposilite, ADR 0019) + server image (GHCR); tag, CHANGELOG, GitHub Release
  (server image and Android SDK are pulled forward into Milestone 1: T-023, T-024; `v0.1.0` published
  2026-11-23 without a CHANGELOG)

### Etap 12 — Feature flags, A/B tests, analytics, push (dropped by [ADR 0040](decisions/0040-developers-first-and-remote-compose-showcase.md): use your own backend)
- [ ] Feature flags on elements and screens, A/B tests with traffic split — T-038
- [ ] Analytics in the panel (screen views, taps, events; self-hosted) — T-037
- [ ] Push notifications from the panel (FCM) — T-036

Original ideas (detailed by T-038/T-037):
Production SDUI systems (Nubank, Yelp, RevenueCat) treat server-driven screens as an
experimentation platform — no release needed to change what a user sees.

- [ ] Screen targeting: serve a different screen variant based on a user attribute (plan, country,
  app version, platform) passed in the request header or JWT claim
- [ ] A/B experiment definition: two or more screen variants with traffic split %; server records
  which variant was served; client tracks which actions happened
- [ ] Gradual rollout: expose a new screen to X% of requests; ramp up / roll back via the admin panel
- [ ] Feature flags: boolean or string flags embedded in the screen response — the DSL can gate
  components behind a flag, the server resolves them without a client release
- [ ] Experiment results dashboard (conversion per variant, action counts)

### Later / chores
- [ ] GIF for README; Gradle configuration cache

---
