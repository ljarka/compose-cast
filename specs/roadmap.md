# Roadmap

> Part of the project constitution: [mission](mission.md) (why) · [tech stack](tech-stack.md)
> (how) · **roadmap** (what and when). One step = one task file in [docs/tasks/](../docs/tasks/README.md)
> (one agent session, one reviewable series of commits). Steps are done in order; the task queue
> holds the detail and the status.

Goal of this roadmap: the three success criteria in the [mission](mission.md#what-success-looks-like-12-months):
a **complete** showcase of Remote Compose, **one click away**, **ready for a talk**. Direction since 2026-12-26: the
showcase first, the product for Android developers second
([ADR 0076](../docs/decisions/0076-showcase-of-remote-compose-first.md)). The sections below "Now" were planned for
earlier missions; what they built stays.

## Now

| # | Step | Done when… |
|---|---|---|
| P1 | The gallery works on a phone and in `/play` (T-110) | Every matrix row says how it behaves in `/play`; the owner has checked on a phone what only tests have run |
| P2 | A public address for the gallery (T-111; needs the owner's host) | "Try it" in the README opens the gallery in a browser |
| P3 | A script for a talk, with recordings (T-112) | A dry run from the script alone works on a fresh server |
| P4 | What the catalog still lacks (T-022) | Each remaining group is demonstrated or marked not applicable with the reason |

Waiting until the owner says so: I3 first real integration (T-065), B3 the 30-minute install.

## Where we were (2026-12-06)

Done: screen model (JSON + DSL), per-request rendering with version negotiation, data sources and
bindings, component catalog (layouts, text, images, cards, buttons, grids, adaptive, a11y), brand
colors, Docker distribution (GHCR, Caddy), Android app without Kotlin (plugin on Reposilite,
release signing), data-dir hot reload, releases `v0.1.0` and `v0.2.0`. The external weather app
(T-025) is no longer a milestone ([ADR 0038](../docs/decisions/0038-weather-app-not-a-milestone.md), owner 2026-12-06);
the server-on-a-VPS-over-HTTPS check moved to B3. Since then: admin panel, visual editor, data wizard,
live screens and dashboards, templates, in-panel phone preview, custom components, component designer
(frozen) and the public Android SDK (H1–H3).

## Earlier steps

### A. Admin panel MVP (T-007, split) — the smallest vertical slice

| # | Step | Done when… |
|---|---|---|
| A1 | `server-store`: SQLite (Exposed), `screens` table with canonical screen JSON, import of `screens/*.json` at first start; *admin mode* serves from the database via `LiveScreens` | A server in admin mode serves the imported screens byte-identically; files mode unchanged |
| A2 | Admin login: users (bcrypt), sessions, roles, first admin from `COMPOSECAST_ADMIN_EMAIL`/`_PASSWORD` | `/admin` redirects to login; the env admin logs in; a viewer cannot edit |
| A3 | Screen list + JSON editor with live `problems()` validation, save as draft | Editing a screen shows errors with JSON paths while typing; a draft does not change what apps see |
| A4 | Publish + history + rollback | Publish makes the draft live within one request (no restart); every publish is a history entry; rollback restores a previous version |
| A5 | App Settings page: app name, applicationId, server URL, brand colors (no logo: ADR 0045) | Brand edits change `/brand` and the rendered screens after save |

### B. See it on a phone

| # | Step | Done when… |
|---|---|---|
| B1 | Generic **compose-cast Preview** app (built from `app-template`, published in GitHub Releases; [ADR 0024](../docs/decisions/0024-generic-preview-app.md)) | Scanning the admin's QR code connects the installed preview app to the owner's server |
| B2 | Draft preview: `__preview` screen per session, QR in the editor (ADR 0013 mechanics) | A saved draft is visible in the preview app before publishing |
| B3 | **Measure "first screen in under 30 minutes"** with the install docs | Fresh VPS (HTTPS via Caddy) → own screen on a phone, time written down; docs fixed until it is < 30 min |

### C. Visual editor (T-029) — no JSON for the owner

| # | Step | Done when… |
|---|---|---|
| C1 | ADR: admin UI technology for the visual editor (HTMX + JS islands vs. a JS framework) | ADR accepted; [tech stack](tech-stack.md) updated if it changes |
| C2 | Component tree + schema-driven property forms for existing screens | Every property of every component is editable in a form; JSON stays in sync |
| C3 | Component palette: add, remove, reorder, nest | A screen can be built from empty without touching JSON |

### D. Start from something that works

| # | Step | Done when… |
|---|---|---|
| D1 | Data source wizard: paste an API URL → field picker → list + detail screens (T-031; before the templates, which need data sources — owner 2026-11-23) | A public API (e.g. TVMaze) becomes a list and a detail screen without JSON |
| D2 | App templates in the admin: news, catalog, events, weather (generic template; T-030; after step G — templates can use live screens and dashboard components) | Choosing a template creates a working multi-screen app in one click |

### G. Live dashboards (owner, 2026-11-24; done after D1 and **before D2 templates**, which build on it)

Static screens stay exactly as they are; **live** is opt-in per screen for advanced screens
([ADR 0029](../docs/decisions/0029-live-screens-websocket-data-updates.md): WebSocket + RC
data-update documents, PoC: 10 updates/s on the emulator).

| # | Step | Done when… |
|---|---|---|
| G1 | Dashboard components on RC `Canvas`: `gauge`, `sparkline`, `kpi` (T-047) | Golden `dashboard.png` at two widths; editable in the visual editor |
| G2 | Live screens: `live.everyMs`, WebSocket `/screens/{id}/live`, data updates in `sdk-android` (T-047) | The demo dashboard moves every second on the emulator with no refresh button; static screens byte-identical |
| G3 | Live edit preview on the same channel (T-032) | An edit in the panel shows on the phone in under 2 s |
| G4 | Phone preview inside the panel: server-rendered PNG from the real RC player under Robolectric, optional amd64 service (T-048; owner 2026-11-24: before E) | Saving an edit updates a phone frame in the editor in under 2 s, no device needed |
| G5 | Custom components written in raw RC JSON, reused by name (T-049, [ADR 0033](../docs/decisions/0033-custom-components-raw-rc-json.md); owner 2026-11-26: before E) | A demo screen uses a custom RC JSON component on the emulator; definitions edited in the panel; an RC upgrade re-validates them |
| G6 | Component designer: draw custom components (shapes, gradients, imported SVG icons, texts, tap areas) on an artboard, compiled to RC JSON (T-057, [ADR 0034](../docs/decisions/0034-component-designer.md); owner 2026-11-26) | The demo `promo-card` drawn in the designer renders like the designer shows it, and only its button navigates |

### H. Public Android SDK (owner, 2026-11-27; [ADR 0035](../docs/decisions/0035-android-sdk-public-api.md))

Keep `app-preview` and `app-template` (zero-code apps), and make `io.composecast:sdk-android` a
first-class Material3-free SDK that both `app-shell` and external Android apps use directly.

| # | Step | Done when… |
|---|---|---|
| H1 | SDK core hardening: `explicitApi()`, `ComposeCastError`, custom `headers` provider, `Closeable`, R8 `consumer-rules.pro`, KDoc (T-058) | `sdk-android` and `protocol` compile with `explicitApi()`; headers sent on REST + WS; unit tests green |
| H2 | High-level Composables: `ComposeCastView`, `ComposeCastNavigator`, `ComposeCastFlow` (T-059) | Single-screen and multi-screen flows work with live screens, back stack, and `onAction` interception, without Material 3 |
| H3 | Dogfood `sdk-android` in `app-shell` (T-060) | `ComposeCastActivity` uses `ComposeCastFlow` / `ComposeCastNavigator`; `app-template` and `app-preview` Maestro flows pass unchanged |
| H4 | External SDK consumer sample, CI verification & developer guide (T-061) | Standalone sample app (no plugin, no `app-shell`) builds `assembleRelease` (R8) against `maven-dry-run`; `docs/guides/android-sdk.md` and README updated |

### I. A real app uses it (success criterion 1)

| # | Step | Done when… |
|---|---|---|
| I1 | SDK consumer sample, CI check and developer guide (T-061 = H4) | A standalone app builds against the published SDK; `docs/guides/android-sdk.md` gets a developer from zero to one screen |
| I2 | **Mixed apps:** native code ↔ server-driven screen in both directions without a refetch — host variables (native → document), app events with arguments (document → native), guide chapter + sample (T-068) | On the emulator a native cart count updates the shown server screen in place, and a server button opens a native screen with arguments |
| I2b | **Lists of on-device data:** a server screen lists items that live only on the phone (host lists + `repeat`; no item value reaches the server), address book demo with PL/FR/NL shipping-address forms (T-085, done 2026-12-19) | On the emulator 200 local contacts show from one document, the server sees no contact values, paging/search swap values in place |
| I3 | First real integration: an existing Android app outside this repository embeds `sdk-android` for one screen (T-065; the owner picks the app and the screen) | The screen ships to the app's users from a compose-cast server; every gap found becomes a generic framework task |

### S. Remote Compose showcase (success criterion 3)

Order follows the RC procedural catalog in [docs/remote-compose.md](../docs/remote-compose.md); every
step adds demo screens + goldens + verified notes.

| # | Step | Done when… |
|---|---|---|
| S1 | Showcase gallery + capability matrix (T-066) | The demo home links one screen per RC group; the catalog has a "Demonstrated" column; README shows the matrix |
| S2 | Community players beyond Android, time-boxed spike (T-067, amends ADR 0022) | Compatibility table of the demo documents in the CMP and C++/Skia players in `docs/remote-compose.md`; no iOS SDK |
| S2b | Create and publish screens from the phone: AI chat in the Preview app, A2UI for the chat controls (T-079, ADR 0047; owner 2026-12-12: before S3) | An editor signs in in the Preview app, chats a screen into a draft, sees it natively and publishes it |
| S2c | MCP tools for agents: an agent (Claude Code, Cursor…) reads the format, writes drafts, validates and renders them; the developer follows the draft live on the phone (T-084; owner 2026-12-19, after `yschimke/livery`'s `livery-mcp`) | Claude Code, connected to an admin-mode server, builds a screen from one sentence as a draft that the Preview app shows live |
| S3 | Canvas: progress, charts, gradients, paths (T-018) | Chart and gradient demos with goldens |
| S4 | Stateful components: tabs, toggles, visibility, host variables (T-017) | Tabs switch on the device without a request |
| S5 | Dynamic values: clock, formatted numbers, light/dark, conditions (T-020) | A live clock and a light/dark screen run on the device |
| S6 | Gestures and effects: long-press, double-tap, ripple, haptics, graphics layer (T-019) | Demo screen with each gesture/effect |
| S7 | RC text input (`TextInputLayout`, alpha25) + native views via `CustomComponent` (T-021) | A search field drives a data-source parameter |
| S8 | Advanced RC: macros/nested docs, compress, swipe to dismiss, sensors, particles, sound, 3D primitives (T-022; done: 3D models T-105, `carousel` T-106, `tilt` T-107, `sound` and `particles` T-108, `include` T-109) | Each feature demonstrated or marked not applicable with the reason |

### M. Several apps per server (owner, 2026-12-20; [ADR 0062](../docs/decisions/0062-several-apps-per-server.md); before S8)

Like apps on one Google Play developer account: create an app first, then its screens, components,
navigation and settings. App URLs are `https://host/{slug}`; the default app stays at the root.

| # | Step | Done when… |
|---|---|---|
| M1 | Apps in the admin database: `apps`, `app_members`, `app_id` everywhere, migration into `default` (T-089) | A v8 database migrates into `default` with every row kept; two apps may share screen ids |
| M2 | Serve every app under `/{slug}`, the default also at `/`, public `GET /apps` (T-090) | Two apps serve different `main` screens; installed apps on the root URL unchanged |
| M3 | Admin: apps list (always), create (empty/template), rename, delete (incl. last), app context, per-app edit roles (T-091) | `/admin` opens the apps list; an editor of app A views app B read-only and cannot edit it |
| M4 | Agent tokens and the phone authoring chat per app (T-092) | A token of app A cannot touch app B |
| M5 | Preview app: choose the app in Settings, link selects it, remembered per server (T-093) | Switching the app in Settings shows the other app's `main` on the emulator |

### Quality (between steps)

~~T-056 (live fan-out, split largest files)~~ done, T-064 (Gradle 10 readiness; blocked on a stable detekt 2.x), ~~T-063 (admin
assets vendored, no CDN — needed for servers without internet)~~ done; strict CSP split off to T-078 (later).

## Deferred and dropped (ADR 0040)

- **Later** — comes back when a real integration needs it: app export + GitHub Actions build +
  Play guide (T-010, ADR 0025; former steps E1–E3), SDK-loaded images (T-027), offline cache (T-028),
  forms (T-034).
- **Not now** (owner, 2026-12-06): publishing `sdk-server` as a JVM library for developers' own
  backends; the compose-cast server stays the only way to serve screens.
- **Frozen:** component designer (T-057) in its current state.
- **Dropped:** TV shows app built only in the admin (T-046, former F3), rest of the AI assistant
  (T-033), Supabase accounts (T-035), push (T-036), analytics (T-037), feature flags / A/B (T-038).

### Built outside the steps (owner requests, 2026-12-17…24)

AI chat follow-ups (T-080, T-082, T-083, T-095), `donut` (T-096), live links (T-097), `/play` (T-098), events to a webhook
(T-099), passwords (T-100, T-101), gaps from Address-book (T-102…T-104).

## Changing this roadmap

Reorder or add steps here first, then mirror the order in the [task queue](../docs/tasks/README.md).
A step that changes an accepted decision starts with an ADR.
