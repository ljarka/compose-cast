# Task queue

**If you are an agent without a specific request from the owner: take the task below whose status
is exactly `ready` (there is at most one), read its file and do exactly that.** Tasks implement the
[roadmap](../../specs/roadmap.md) in its order.

| Task | Roadmap | Status |
|---|---|---|
| [T-110 The gallery works on a phone and in `/play`](T-110-gallery-complete-in-both-players.md) | Roadmap P1 | in progress (built; the owner checks on a phone) |
| [T-111 A public address for the gallery](T-111-public-demo.md) | Roadmap P2 | queued (after T-110; needs the owner: host and address) |
| [T-112 A script for showing Remote Compose in a talk](T-112-talk-kit.md) | Roadmap P3 | queued (after T-111) |
| [T-022 Advanced RC features (templates/nested docs, drag, sensors, 3D)](T-022-advanced-rc-features.md) | Roadmap P4, S8 | queued (after T-112) |
| [T-065 First real integration: the Address-book app](T-065-first-real-integration.md) | Roadmap I3 | later (ADR 0076; when resumed: release key, distribution) |
| [T-102 Compress screen documents on the wire](T-102-compress-screen-documents.md) | I3 gap (T-065) | done (`8f11762`) |
| [T-104 `GET /version` reports the real release](T-104-version-endpoint.md) | I3 gap (T-065) | done (`3196b27`) |
| [T-103 Plural forms for on-device counts](T-103-plural-forms.md) | I3 gap (T-065) | done |
| [T-107 `modifier.tilt`: components that follow the tilt of the phone](T-107-tilt.md) | Roadmap S8 (part of T-022) | done |
| [T-108 `modifier.sound` and `modifier.particles`: a sound or confetti after a tap](T-108-sound-and-particles.md) | Roadmap S8 (part of T-022) | done |
| [T-109 `include`: one screen as a part of others](T-109-include.md) | Roadmap S8 (part of T-022) | done |
| [T-106 `carousel`: pages that come to rest under the finger](T-106-carousel.md) | Roadmap S8 (part of T-022) | done |
| [T-105 `model3d`: 3D models from `.glb` files](T-105-3d-models.md) | components (owner request) | done (`3da6a6d`) |
| [T-101 One password for the whole server](T-101-server-password.md) | components (owner request) | done |
| [T-100 A password for `/play`](T-100-play-password.md) | components (owner request) | done |
| [T-097 Live links and `/updates`: change the app on every connected device](T-097-live-links-and-updates.md) | components (owner request) | done |
| [T-098 `/play`: an app in the browser](T-098-play-page.md) | components (owner request) | done |
| [T-099 App events to a webhook](T-099-app-events-webhook.md) | components (owner request) | done |
| [T-096 `donut`: a ring of shares that follows on-device values](T-096-donut-component.md) | components (owner request) | done |
| [T-095 AI chat observability: per-turn traces and a provider probe](T-095-ai-chat-observability.md) | quality (T-079/T-080 follow-up) | done (`93497e0`) |
| [T-061 Android SDK consumer sample, CI verification & developer guide](T-061-sdk-consumer-sample-and-docs.md) | Roadmap I1 | done (`a247155`) |
| [T-072 Player version header carries the built-with RC version](T-072-player-version-header.md) | quality (T-021 prerequisite) | done (`3ff0d35`) |
| [T-073 Unified pointer input PoC + global flag (reverted)](T-073-unified-pointer-input.md) | quality | done (`606dc98`) |
| [T-068 Mixed apps: a two-way bridge between native code and server-driven screens](T-068-mixed-apps-native-bridge.md) | Roadmap I2 | done (`2969929`) |
| [T-066 Remote Compose showcase: gallery + capability matrix](T-066-remote-compose-showcase.md) | Roadmap S1 | done (`d0f4486`) |
| [T-074 Admin visual language „granat + piasek" (owner-driven)](T-074-admin-granat-redesign.md) | owner request 2026-12-08 | done (`c404fd7`; `data-binding.png` → T-075) |
| [T-056 Live screen fan-out and refactoring of largest files](T-056-live-fanout-and-refactoring.md) | quality | done (`d62e6cc`) |
| [T-064 Gradle 10 readiness: detekt 2.x and no deprecated Kotlin DSL](T-064-gradle-10-readiness.md) | quality | blocked: detekt 2.x stable for Kotlin 2.4 (checked 2026-12-11; DSL part done `2e07fcc`) |
| [T-079 Create and publish screens from the phone: AI chat in the Preview app (A2UI for the chat)](T-079-phone-authoring-chat.md) | showcase (owner idea 2026-12-12) | done (`7160b7f`) |
| [T-080 The screen AI learns from its fixed mistakes (lessons approved by people)](T-080-ai-lessons.md) | T-079 follow-up (owner 2026-12-17) | done (`f578f40`) |
| [T-082 Navigation in the AI chat: ask for the target screen, create an empty one](T-082-ai-navigation-targets.md) | T-079 follow-up (owner 2026-12-17) | done (`d4c5d4e`) |
| [T-083 An inspiration photo in the phone chat](T-083-inspiration-images.md) | T-079 follow-up (owner 2026-12-17) | done (`6e9ea43`) |
| [T-081 Numbers in `value` fields, brand colors in custom `args`](T-081-numbers-in-value-fields.md) | quality (T-080 error analysis) | done (`9a4e16b`, brand colors in `args` after it) |
| [T-018 Canvas: progress bar, bar/area charts, rating, gradient backgrounds](T-018-canvas-charts.md) | Roadmap S3 | done (`8c2655e`) |
| [T-017 Stateful components (tabs, toggles, visibility)](T-017-stateful-components.md) | Roadmap S4 | done (`a5ff2fe`) |
| [T-020 Dynamic values (clock, light/dark, conditions)](T-020-dynamic-values.md) | Roadmap S5 | done (`6262d14`) |
| [T-019 Gestures and visual effects](T-019-gestures-effects.md) | Roadmap S6 | done (`4f9830b`) |
| [T-021 Text input (RC-native, alpha25) + native components via `CustomComponent`](T-021-native-components.md) | Roadmap S7 | done (`49392ed`) |
| [T-085 Lists of on-device data: `repeat` over host lists (address book demo)](T-085-host-lists-local-data.md) | I2 follow-up (owner 2026-12-19) | done (`4b0c86e`) |
| [T-084 MCP tools for agents: edit screens from Claude Code, see them on the phone](T-084-mcp-tools-for-agents.md) | Roadmap S2c (owner 2026-12-19) | done (`dbced51`) |
| [T-086 Native toolbar and bottom navigation driven by the server](T-086-native-toolbar-and-bottom-navigation.md) | I2 follow-up (owner 2026-12-19) | done (`c0d7cb1`) |
| [T-087 The Preview app and no-code apps draw the toolbar and bottom navigation](T-087-shell-draws-app-chrome.md) | I2 follow-up (owner 2026-12-20) | done (`1d20434`) |
| [T-088 The admin phone preview draws the toolbar and bottom navigation](T-088-admin-phone-preview-chrome.md) | I2 follow-up (owner 2026-12-20) | done (`55daf99`, `b7c7b24`, `ebd9127`) |
| [T-089 Several apps per server: apps in the admin database](T-089-apps-in-the-store.md) | Roadmap M1 (owner 2026-12-20, ADR 0062) | done (`52884cc`) |
| [T-090 Several apps per server: serve every app under `/{slug}`, `GET /apps`](T-090-serve-apps-under-a-path.md) | Roadmap M2 | done (`2e94e15`) |
| [T-091 Several apps per server: apps in the admin panel, roles per app](T-091-admin-apps.md) | Roadmap M3 | done (`f9ffa99`) |
| [T-092 Several apps per server: multi-app MCP and phone authoring chat](T-092-agents-per-app.md) | Roadmap M4 | done (`95a1360`) |
| [T-093 Several apps per server: choose the app in the Preview app](T-093-preview-app-picker.md) | Roadmap M5 | done (`62e48d1`) |
| [T-094 MCP: create apps, brand, home screen, custom components and media](T-094-mcp-builds-whole-apps.md) | M4 follow-up (owner 2026-12-20, ADR 0063) | done (`8d7be20`) |
| [T-045 Generic Preview app + draft preview](T-045-preview-app.md) | Roadmap B | later (ADR 0076) — B1 Preview app + `/connect`, B2 draft preview done; B3 needs a fresh VPS with a domain |
| [T-075 Admin screenshots with the renderer on the host](T-075-admin-screenshots-host-renderer.md) | quality (split from T-074) | later (re-records `data-binding.png`; no arm64 image upstream) |
| [T-078 Admin: inline JS/CSS into files, CSP without `unsafe-inline` for scripts](T-078-admin-inline-js-strict-csp.md) | quality (split from T-063) | later (when outside teams use the panel or a security review asks) |
| [T-076 Headless document check: lay out every rendered document with `remote-core`](T-076-headless-document-check.md) | quality (Kobento review 2026-12-11) | later (owner picks the slot; spike first) |
| [T-077 Preview playground: host values and theme in the admin phone preview](T-077-preview-playground-host-values.md) | G4 / I2 follow-up (Kobento review 2026-12-11) | later (owner picks the slot) |
| [T-057 Component designer (draw on an artboard)](T-057-component-designer.md) | Roadmap G6 | later (frozen by ADR 0040: the current designer stays; multi-select, Bézier pen, images only on demand) |
| [T-010 Settings export (properties + icon)](T-010-app-export.md) | Etap 9 | later (ADR 0040: no-code export deferred; design kept) |
| [T-027 Images loaded by the SDK (lists)](T-027-sdk-loaded-images.md) | Etap 5 | later (when a real integration needs long image lists) |
| [T-028 Offline: disk cache of the last screen](T-028-offline-disk-cache.md) | Etap 7 | later (when a real integration needs offline) |
| [T-034 Forms and submit](T-034-forms-submit.md) | Etap 10 | later (when a real integration needs forms; needs T-021) |

Open rows are in priority order, mirroring "Now" in [specs/roadmap.md](../../specs/roadmap.md) (owner 2026-12-26,
[ADR 0076](../decisions/0076-showcase-of-remote-compose-first.md): the showcase of Remote Compose first): gallery on a phone
and in `/play` (T-110) → public address (T-111) → script for a talk (T-112) → the rest of the catalog (T-022).
`later` rows come back when a demo or a real integration needs them, T-065 and T-045 B3 when the owner says so.
Reorder the roadmap first, then this table. Statuses `later` and `dropped` are never picked
automatically.
Owner, 2026-11-08 / 2026-11-11 ([ADR 0017](../decisions/0017-apps-in-own-repositories.md)): every
real app lives in its own repository and needs no framework code changes — server from the published
image on a VPS, app = `app-template` configured; missing features are added here, generically.
(The weather app is no longer a milestone: [ADR 0038](../decisions/0038-weather-app-not-a-milestone.md).)
**Everything app-specific must be editable in the admin panel** (T-007) — never backend code.
Distribution like Immich ([ADR 0018](../decisions/0018-distribution-like-immich.md)): compose file +
`example.env` from GitHub Releases, image on GHCR, Android SDK + Gradle plugin on the owner's Reposilite
([ADR 0019](../decisions/0019-self-hosted-maven-reposilite.md)); apps stay branded, one repository each.
T-012…T-022 (owner, 2026-11-07: support every component Remote Compose can express) cover the
catalog in [docs/remote-compose.md → Procedural catalog](../remote-compose.md).

Statuses: `ready` (start now; only one task at a time) · `queued (after T-xxx)` · `in progress` ·
`blocked: reason` · `needs design detail` · `later` · `dropped` · `done` (+ commit hash once committed).
When a task is done, the next `queued` task becomes `ready`.

## Done and dropped

Finished tasks stay here for the commit hash and their file (the design record); never picked again.

| Task | Roadmap | Status |
|---|---|---|
| [T-063 Admin assets: HTMX and CodeMirror vendored, no CDN at runtime](T-063-admin-assets-csp-no-cdn.md) | quality | done (`7401a32`) |
| [T-001 Typed actions](T-001-typed-actions.md) | Etap 2 | done (`8c8dabb`) |
| [T-002 Serializable screen model + JSON screens](T-002-screen-model-json.md) | Etap 2 | done (`8e3e935`) |
| [T-003 Per-request rendering, route params, ETag](T-003-per-request-rendering.md) | Etap 2 | done (`d2c4de6`) |
| [T-009 Backend in one command (Docker)](T-009-docker.md) | Etap 6 | done (`7405b52`) |
| [T-006 Data sources](T-006-data-sources.md) | Etap 4 | done (`c6b0b3a`) |
| [T-008 Local state spike](T-008-local-state-spike.md) | Etap 5/10 | done (`0cc6cae`) |
| [T-011 `app-template` configurable without code](T-011-app-template-config.md) | Etap 7 | done (`ba52457`, completed in `dc64663`) |
| [T-023 Server distribution like Immich (GHCR + release assets)](T-023-app-repositories.md) | Etap 6 | done (`2df0dc0`; owner: first GitHub Release, HTTPS check on the VPS) — ADR 0018 |
| [T-024 Android artifacts on Reposilite + `io.composecast.app` plugin](T-024-android-artifacts.md) | Etap 6 | done (`51aa515`; owner: Reposilite on the VPS + GitHub secrets, then a release publishes) |
| [T-012 Layout containers and common modifiers](T-012-layout-containers.md) | Etap 5 | done (`a444bf4`) — the weather app needs rows/columns |
| [T-013 Text/image options, Icon, Divider, Card, button variants](T-013-text-image-styling.md) | Etap 5 | done (`b75647f`) |
| [T-004 Version negotiation](T-004-version-negotiation.md) | Etap 7 | done (`da06bdd`) |
| [T-014 Scrolling, Flow, galleries, grids](T-014-scroll-flow-gallery.md) | Etap 5 | done (`70e3329`) |
| [T-015 Adaptive layouts (FitBox, collapsible)](T-015-adaptive-layouts.md) | Etap 5 | done (`532da5c`) |
| [T-016 Accessibility semantics](T-016-accessibility.md) | Etap 5 | done (`bd3cd2c`) |
| [T-026 Image fetch hardening (no private addresses)](T-026-image-fetch-hardening.md) | Etap 6 | done (`3c81c74`) |
| [T-039 Split large files and long AGENTS.md](T-039-split-large-files.md) | chores | done (`5c145b0`) — renderer → `render/` package, protocol model in 4 files, demo screens one per file |
| [T-043 App bar shows the screen id while loading](T-043-shell-loading-title.md) | Etap 7 | done (`7241097`) |
| [T-040 Brand theme colors for component defaults](T-040-brand-theme-colors.md) | Etap 5 | done (`a88be28`) |
| [T-041 Lookups keyed by more than one value (day/night)](T-041-compound-lookup-keys.md) | Etap 4 | done (`9689de6`) |
| [T-042 Reload the data directory without a restart](T-042-reload-data-dir.md) | Etap 6 | done (`383c443`) |
| [T-044 Release signing configured by the app repository](T-044-release-signing.md) | Etap 6 | done (`72bb93c`) |
| [T-007 Admin panel MVP](T-007-admin-panel.md) | Etap 8 | done (`6ba75e7`) — A1–A5: `server-store`, admin mode, login + roles, editor + drafts, publish + history + rollback, settings, admin mode in Docker |
| [T-029 Visual screen editor (no JSON)](T-029-visual-screen-editor.md) | Etap 8 | done (`69010e0`) — C1 ADR 0028, C2 tree + generated forms, C3 palette; acceptance test rebuilds the weather `main` |
| [T-031 Data source wizard (URL → screens)](T-031-data-source-wizard.md) | Etap 8 | done (`001e06c`) — W1 probe + heuristics, W2 wizard (TVMaze list + detail on the emulator), W3 field picker + data source form |
| [T-047 Live screens + dashboard components](T-047-live-dashboards.md) | Roadmap G1–G2 | done (`99a932a`) — gauge/sparkline/kpi, live screens over a WebSocket, app keeps them current |
| [T-032 Live preview on a phone](T-032-live-preview.md) | Roadmap G3 | done (`1087b4b`) — one live preview per editor and screen, every saved edit on the phone in ~1 s (ADR 0030) |
| [T-030 App templates](T-030-app-templates.md) | Etap 8 | done (`4ab4a14`) — News, Shop, Events, Weather (live), Blank; Templates page applies drafts + Publish all (ADR 0031) |
| [T-048 Phone preview inside the admin panel](T-048-in-panel-phone-preview.md) | Roadmap G4 | done (`c06d5ea`) — optional `preview-renderer` service (real player under Robolectric, linux/amd64), phone frame in the visual editor, edit → image 0.14 s (ADR 0032) |
| [T-049 Custom components written in RC JSON](T-049-custom-components-rc-json.md) | Roadmap G5 | done (`12697bc`) — custom components in raw RC JSON, admin Components page, palette, ADR 0033 |
| [T-058 Android SDK core hardening (`explicitApi()`, errors, headers, R8)](T-058-sdk-android-core-hardening.md) | Roadmap H1 | done (`615bfdb`) |
| [T-059 High-level Android SDK Composables (`ComposeCastView`, `ComposeCastFlow`)](T-059-sdk-android-high-level-composables.md) | Roadmap H2 | done (`53459c9`) |
| [T-060 Dogfood `sdk-android` in `app-shell`](T-060-dogfood-sdk-in-app-shell.md) | Roadmap H3 | done (`95dba97`) |
| [T-062 AI-generated screen layout in the visual editor](T-062-ai-screen-layout.md) | Etap 8 (T-033) | done (`10a6bcf`) |
| [T-050 Close CI verification gaps (`app-templates` and `sdk-android` tests)](T-050-ci-gaps-and-sdk-android-tests.md) | quality | done (`9ec5ede`) |
| [T-051 Server security hardening (SSRF, login rate limit, 500, CSP)](T-051-server-security-hardening.md) | quality | done (`3fa809d`) |
| [T-052 Android client cleanup (single OkHttp engine, timeouts, release logging)](T-052-sdk-android-cleanup.md) | quality | done (`8cb0af1`) |
| [T-053 SQLite schema migrations, foreign keys, and expired session cleanup](T-053-sqlite-migrations-and-sessions.md) | quality | done (`1a73521`) |
| [T-054 Server I/O offloading, database-aware `/health`, and graceful shutdown](T-054-server-io-health-shutdown.md) | quality | done (`feb2023`) |
| [T-055 Static analysis (`detekt`) and `explicitApi()` for published libraries](T-055-explicit-api-and-detekt.md) | quality | done (`97b83d6`) |
| [T-067 Spike: compose-cast documents in community RC players (beyond Android)](T-067-community-players-spike.md) | Roadmap S2 | done (2026-12-06) |
| [T-069 Click-to-select on the phone preview](T-069-phone-preview-click-to-select.md) | Roadmap G4 follow-up | done (2026-12-07) |
| [T-070 Undo / Redo for visual edits & delete safety](T-070-visual-editor-undo-redo.md) | Roadmap C3 follow-up | done (2026-12-07) |
| [T-071 Brand color tokens in screen components & color picker](T-071-brand-colors-in-screens.md) | Roadmap C3 follow-up | done (2026-12-07) |
| [T-005 iOS spike](T-005-ios-spike.md) | Etap 3 | dropped (Android only, ADR 0022) |
| [T-025 Milestone 1: weather app in its own repo + measurements](T-025-weather-app-milestone.md) | Etap 6 | dropped (owner 2026-12-06, ADR 0038) — repository, screenshots and measurements were done; VPS/HTTPS check moved to roadmap B3 |
| [T-046 Milestone 2: TV shows app built only in the admin](T-046-tv-shows-milestone.md) | Roadmap F | dropped (ADR 0040) |
| [T-033 AI assistant in the panel](T-033-ai-assistant.md) | Etap 8 | dropped (ADR 0040; AI screen layout shipped in T-062) |
| [T-035 App user accounts (Supabase)](T-035-app-user-auth-supabase.md) | Etap 10 | dropped (ADR 0040) |
| [T-036 Push notifications (FCM)](T-036-push-notifications.md) | Etap 12 | dropped (ADR 0040) |
| [T-037 Analytics in the panel](T-037-analytics.md) | Etap 12 | dropped (ADR 0040) |
| [T-038 Feature flags and A/B tests](T-038-feature-flags-ab.md) | Etap 12 | dropped (ADR 0040) |

## Context budget (ADR 0023)

Read only: root `AGENTS.md` → the task file → the `AGENTS.md` of the modules in its `Module:` line
(plus the ADRs they link). Do not load other modules. If a task needs more, split it.

## Working a task

1. Set its status to `in progress` here.
2. Follow the task file; when reality differs from the plan, update the task file first, then code.
3. Finish with the [Definition of Done](../../AGENTS.md#definition-of-done-every-task) and
   `./scripts/verify.sh`.
4. Mark it `done`, set the next task to `ready`, tick the [feature checklist](../feature-checklist.md) boxes, and make sure the
   next task is specified well enough to start (files, acceptance criteria) — a fresh agent must be
   able to continue without asking. Commit the finished work (AGENTS.md rule 7); push only when the owner asks.

## Task file template

```markdown
# T-NNN — Title
Status: … · Roadmap: Etap N · Depends on: …

## Goal
## Why (links to ADRs)
## Design
## Steps (files to touch)
## Acceptance criteria
## Verification
## Docs to update
## Out of scope
```
