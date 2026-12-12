# T-078 — Admin: inline JS/CSS into files, CSP without `'unsafe-inline'` for scripts

Status: later (split from T-063 by the owner, 2026-12-12) · Roadmap: quality · Depends on: T-063 (done: vendored assets, ADR 0046) · Module: server-admin

## Goal

The admin panel runs under a CSP without `'unsafe-inline'` in `script-src`: every script is a file
served by the panel itself.

## Why

- The CSP in `AdminPanel.kt` (`SecurityHeaders` → `onCallRespond`) is still
  `script-src 'self' 'unsafe-inline'`. `'unsafe-inline'` in `script-src` removes most of the XSS
  protection T-051 added: one escaping mistake in a template is enough to run script. The admin
  shows data from external APIs (data source wizard, field picker) and content typed by other panel
  users, so this would matter if escaping ever slipped. No such hole is known, and Freemarker escapes
  by default (`HTMLOutputFormat`). That's why this task is `later`.
- About 1,130 lines of JavaScript and 420 lines of CSS live inline in `.ftl` templates (counted
  2026-12-06, before T-074's redesign: **recount first**): `visual.ftl` 373 JS, `_layout.ftl` 358 JS +
  280 CSS, `_json_editor.ftl` 279 JS + 39 CSS, `screens.ftl` 49, `users.ftl` 32, `templates.ftl`
  24 JS + 27 CSS, `designer.ftl` 18 JS + 78 CSS. They cannot be linted, cached or tested in isolation.

**When to pick it up:** teams outside the owner start using the panel, a security review asks for
it, or a template-escaping bug is found.

## Design

- **ADR first** (amends 0046 point 4): "No inline scripts; CSP without `unsafe-inline` for scripts".
- **Inline JS → files** in `admin-assets/`: one `.js` file per page/partial (`layout.js`,
  `json-editor.js`, `visual.js`, `screens.js`, `users.js`, `templates.js`, `designer-page.js`). The
  template values inside inline scripts move into `data-*` attributes or a
  `<script type="application/json">` block (as `designer.ftl` already does for
  `#definition`/`#brand`). JSON data blocks are allowed under a strict `script-src`.
- **One static route** `/admin/assets/**` (extend the `vendor` route from ADR 0046) with a content
  hash or version query for cache busting. The three ad-hoc routes (`/admin/components/designer.js`,
  `/admin/components/component-ai.js`, `/admin/screens/{id}/visual/ai.js`) move to it.
- **Inline `<style>` blocks → `admin.css`** (+ `designer.css` if it keeps the file small).
- **CSP target:** `default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; …`.
  `style-src 'unsafe-inline'` stays: ~120 `style="…"` attributes and the styles HTMX injects
  (a separate follow-up). Set `htmx.config.includeIndicatorStyles = false` only if the indicator CSS
  moves to `admin.css`.
- The interactive Wasm preview (`/admin/rc-player/`) keeps its own CSP (ADR 0046 point 5).
- No `hx-on*` attributes and no `javascript:` URLs exist today (checked 2026-12-06). Keep it that
  way, because they would need `unsafe-inline`/`unsafe-eval`.

## Steps (files to touch)

1. ADR + `docs/decisions/README.md`.
2. Static route in `AdminPanel.kt`; remove the three ad-hoc JS routes in `ComponentPages.kt` and
   `ScreenAiPages.kt`; update the `<script src>`s in `designer.ftl` and `visual.ftl`.
3. Move inline scripts and styles page by page; after each page run its Playwright test.
4. Tighten the CSP; assert it in `AdminVendorAssetsTest` (it already reads the header).
5. `scripts/check-architecture.sh` fails on `<script>` without `src` (except
   `type="application/json"`) in `server-admin/src/main/resources/templates/**`.

## Acceptance criteria

- The CSP header on every admin page (except `/admin/rc-player/`) has no `'unsafe-inline'` in
  `script-src`.
- No CSP violation in the browser console on any admin page (Playwright: collect `console` errors
  containing `Content Security Policy` and fail on any).
- The `/admin` pages look the same (screenshots before/after: screens list, visual editor, JSON
  editor, designer, settings).

## Verification

`./scripts/verify.sh`, `./gradlew :server-admin:playwrightTest`, `./scripts/verify.sh --docker`.

## Docs to update

`server-admin/AGENTS.md` (assets layout, CSP rule), new ADR, `docs/admin-ui-map.md` if IDs change,
`docs/history.md`, `specs/tech-stack.md`.

## Out of scope

Removing `style="…"` attributes / `style-src 'unsafe-inline'`; splitting `designer.js` into modules
(no bundler); upgrading HTMX or CodeMirror.
