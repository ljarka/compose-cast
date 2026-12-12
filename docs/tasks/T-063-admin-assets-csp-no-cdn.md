# T-063 — Admin assets: HTMX and CodeMirror vendored, no CDN at runtime

Status: done (`7401a32`, 2026-12-12) · Roadmap: quality · Depends on: — · Module: server-admin

**Split by the owner on 2026-12-12.** This task now covers only the cheap part with a direct effect,
the CDN. Moving inline JS/CSS into files and a CSP without `'unsafe-inline'` for scripts went to
[T-078](T-078-admin-inline-js-strict-csp.md) (`later`). The original design is in git history
(this file before the split).

## Goal

The admin panel works on a server without internet access: HTMX and CodeMirror ship in the jar
instead of loading from `unpkg.com`.

## Why

HTMX 2.0.11 (`_layout.ftl`) and CodeMirror 5.65.21 (`_json_editor.ftl`) were loaded from
`https://unpkg.com` at runtime. A VPS without outbound internet, a corporate proxy or an unpkg outage
left the panel without HTMX, and the visual editor, palette and forms stopped working.

## Result (2026-12-12)

[ADR 0046](../decisions/0046-vendored-admin-assets.md) amends 0012 and 0037.

- 16 files (HTMX + 15 CodeMirror files, the same paths as on unpkg) are in
  `server-admin/src/main/resources/admin-assets/vendor/{htmx-2.0.11,codemirror-5.65.21}/` with their
  `LICENSE` (~600 KB). Every file matched the templates' `sha384` SRI hash when downloaded.
- `staticResources("/assets/vendor", "admin-assets/vendor")` in `AdminPanel.kt` serves them
  publicly with `Cache-Control: public, max-age=31536000, immutable`. The templates point at
  `/admin/assets/vendor/…` and keep `integrity`.
- CSP: `unpkg.com` is gone from `script-src`/`style-src`. `'unsafe-inline'` stays (T-078).
- Exception: the interactive Wasm preview proxy (`RcPlayerProxy.kt`) still fetches the player
  from unpkg on the server side and caches it (~23 MB, ADR 0046 point 5).
- Tests: `AdminVendorAssetsTest` (served bytes = SRI hashes, immutable cache, no CDN in the CSP or
  the templates); Playwright `panel works with the internet cut off` (every request outside the
  server aborted; HTMX + CodeMirror with folding load, and no external request is made).
