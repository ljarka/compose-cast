# T-063 — Admin assets: no inline JS/CSS, strict CSP, no CDN at runtime

Status: ready (T-064 blocked on detekt 2.x, 2026-12-11); starts with an ADR amending 0012/0037 · Roadmap: quality · Depends on: T-056 (it splits `VisualPages.kt`; do not fight over the same files) · Module: server-admin

## Goal

The admin panel works on a server without internet access and runs under a CSP without
`'unsafe-inline'` for scripts: every script is a file served by the panel itself, and HTMX +
CodeMirror are bundled in the jar instead of loaded from `unpkg.com`.

## Why

- Self-hosted is the product ([mission](../../specs/mission.md)), but the panel loads HTMX 2.0.11
  (`_layout.ftl:301`) and CodeMirror 5.65.21 (`_json_editor.ftl:5`) from `https://unpkg.com` at
  runtime. A VPS without outbound internet, a corporate proxy or an unpkg outage leaves the panel
  without HTMX — the visual editor, palette and forms stop working (the JSON editor falls back to a textarea).
- The CSP in `AdminPanel.kt` (`onCallRespond`, ~line 285) is
  `script-src 'self' 'unsafe-inline' https://unpkg.com; style-src 'self' 'unsafe-inline' https://unpkg.com`.
  `'unsafe-inline'` in `script-src` removes most of the XSS protection T-051 added: one escaping
  mistake in a template is enough to run script.
- About 1,130 lines of JavaScript and 420 lines of CSS live inline in `.ftl` templates (counted
  2026-12-06): `visual.ftl` 373 JS, `_layout.ftl` 358 JS + 280 CSS, `_json_editor.ftl` 279 JS + 39 CSS,
  `screens.ftl` 49, `users.ftl` 32, `templates.ftl` 24 JS + 27 CSS, `designer.ftl` 18 JS + 78 CSS.
  They cannot be linted, cached or tested in isolation, and they make the templates hard to read.
- Changes accepted decisions: ADR 0012 (HTMX from CDN) and ADR 0037 (CodeMirror from CDN) →
  **start with a new ADR** that amends both (AGENTS.md rule 6).

## Design

- **ADR first** (next free number): "Admin assets are served by the panel: vendored HTMX/CodeMirror,
  no inline scripts, CSP without `unsafe-inline` for scripts". Amends 0012 and 0037; update their rows
  in `docs/decisions/README.md` and the Admin UI row in `specs/tech-stack.md`.
- **Vendoring, no npm:** copy the exact files now loaded (same versions; their SRI hashes in the
  templates prove the bytes) into `server-admin/src/main/resources/admin-assets/vendor/htmx-2.0.11/`
  and `.../vendor/codemirror-5.65.21/`, with each project's `LICENSE` file next to them. Record versions and
  the upgrade procedure in `server-admin/AGENTS.md` (download → compare the SRI hash → replace the folder).
- **One static route** for `/admin/assets/**` from `admin-assets/` (Ktor `staticResources`), with
  long-lived `Cache-Control` and the version in the path (or a content hash query) so a new release
  busts the cache. The three existing ad-hoc routes (`/admin/components/designer.js`,
  `/admin/components/component-ai.js`, `/admin/screens/{id}/visual/ai.js`) move to it.
- **Inline JS → files:** one `.js` file per page/partial (`layout.js`, `json-editor.js`, `visual.js`,
  `screens.js`, `users.js`, `templates.js`, `designer-page.js`). The few template values inside the
  inline scripts (one `${…}` each in `_layout`, `_json_editor`, `visual`, `screens`) move into `data-*`
  attributes or a `<script type="application/json">` block (as `designer.ftl` already does for
  `#definition`/`#brand`) — JSON data blocks are allowed under a strict `script-src`.
- **Inline `<style>` blocks → `admin.css`** (+ `designer.css` if it keeps the file small).
- **CSP target:** `default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; …`
  (no `unpkg.com` anywhere). `style-src 'unsafe-inline'` stays in this task: ~120 `style="…"`
  attributes in templates (visual 38, designer 17, component 14, users 13, templates 11, …) and
  styles HTMX injects; removing them is a follow-up, not this task. Set
  `htmx.config.includeIndicatorStyles = false` only if the indicator CSS moves to `admin.css`.
- No `hx-on*` attributes and no `javascript:` URLs exist today (checked 2026-12-06); keep it that way —
  they would need `unsafe-inline`/`unsafe-eval`.

## Steps (files to touch)

1. ADR + `docs/decisions/README.md` + `specs/tech-stack.md`.
2. `admin-assets/vendor/…` (files + licenses); `_layout.ftl` and `_json_editor.ftl` load them from
   `/admin/assets/…` (drop `integrity`/`crossorigin` or keep `integrity` with the same hashes).
3. Static route in `AdminPanel.kt`; remove the three ad-hoc JS routes in `ComponentPages.kt` and
   `ScreenAiPages.kt`; update the `<script src>`s in `designer.ftl` and `visual.ftl`.
4. Move inline scripts and styles page by page; after each page run its Playwright test.
5. Tighten the CSP in `AdminPanel.kt`; assert it in `LoginRateLimiterTest` (it already reads the
   header) or a new `AdminCspTest`.
6. A check that keeps it so: `scripts/check-architecture.sh` fails on `<script>` without `src`
   (except `type="application/json"`) in `server-admin/src/main/resources/templates/**` and on
   `unpkg.com`/`jsdelivr` anywhere in `server-admin/src/main`.

## Acceptance criteria

- `grep -rn "unpkg\|jsdelivr" server-admin/src/main` finds nothing.
- The CSP header on every admin page has no `'unsafe-inline'` in `script-src` and no external host.
- The panel works with the network to the internet cut (Playwright test with a route that aborts
  every request outside `localhost`): visual editor add/move/delete, JSON editor with folding,
  designer, templates page, users page.
- No CSP violation in the browser console on any admin page (Playwright: collect `console` errors
  containing `Content Security Policy` and fail on any).
- The `/admin` pages look the same (compare screenshots before/after for: screens list, visual
  editor, JSON editor, designer, settings).

## Verification

`./scripts/verify.sh`, `./gradlew :server-admin:playwrightTest`, `./scripts/verify.sh --docker`
(the image must still serve the assets).

## Docs to update

`server-admin/AGENTS.md` (assets layout, vendored versions + upgrade steps, CSP rule), new ADR,
`docs/admin-ui-map.md` if IDs change, `docs/history.md`, `specs/tech-stack.md`.

## Out of scope

- Removing `style="…"` attributes / `style-src 'unsafe-inline'` (follow-up task).
- Splitting `designer.js` (2,055 lines) into modules — only if it becomes necessary; no bundler.
- Upgrading HTMX or CodeMirror (6.x) — same versions, only moved.
