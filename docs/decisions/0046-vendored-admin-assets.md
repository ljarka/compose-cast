# 0046 — Admin assets are vendored: HTMX and CodeMirror served by the panel, no CDN

- Status: Accepted (owner, 2026-12-12)
- Date: 2026-12-12
- Amends: [0012](0012-admin-ui-technology.md) (HTMX from `unpkg.com`) and
  [0037](0037-json-code-editor-codemirror.md) (CodeMirror 5 from `unpkg.com`)

## Context

The admin panel loaded HTMX 2.0.11 and CodeMirror 5.65.21 from `unpkg.com` at runtime. A server
without outbound internet, a corporate proxy or an unpkg outage left the panel without HTMX, and
the editor, palette and forms then stopped working. Self-hosting is the product
([mission](../../specs/mission.md)). T-063 planned this together with moving ~1,100 lines of inline
JS out of the templates for a strict `script-src`. The owner split it on 2026-12-12: the CDN part
is cheap and has a direct effect, while the inline-JS/CSP part costs several sessions and is
deferred ([T-078](../tasks/T-078-admin-inline-js-strict-csp.md)).

## Decision

1. **Vendored, same versions, no npm:** the exact files the templates loaded are copied into
   `server-admin/src/main/resources/admin-assets/vendor/htmx-2.0.11/` and
   `…/vendor/codemirror-5.65.21/` (same paths as on unpkg under the package root), each folder
   with its project's `LICENSE` (HTMX: 0BSD, CodeMirror: MIT). All 16 files matched the templates'
   `sha384` SRI hashes when downloaded.
2. **Served by the panel** at `/admin/assets/vendor/**` (Ktor `staticResources`). Public, because
   they're open-source files with no user data. The version is in the path, so the response is
   `Cache-Control: public, max-age=31536000, immutable`.
3. **Templates keep the `integrity` hashes** (same-origin SRI still checks the bytes); `crossorigin`
   is gone.
4. **CSP:** `unpkg.com` removed from `script-src` and `style-src`. `'unsafe-inline'` stays (T-078).
5. **One exception, the interactive Wasm preview** (`RcPlayerProxy.kt`): the server fetches
   `@yschimke/remote-compose-player-cmp` from unpkg on first use and caches it in `java.io.tmpdir`
   (~23 MB, too large for the image). Without internet only that preview is unavailable. The browser
   still never contacts a CDN.

## Consequences

- The panel works on a server without internet access (except the interactive Wasm preview).
- The jar grows by ~600 KB.
- **Upgrading** HTMX or CodeMirror: download the new files from
  `https://unpkg.com/<pkg>@<version>/<path>`, compute
  `sha384-$(openssl dgst -sha384 -binary FILE | openssl base64 -A)`, add a new versioned folder,
  update `src`/`href` + `integrity` in `_layout.ftl` / `_json_editor.ftl`, delete the old folder.
  `AdminVendorAssetsTest` fails if the bytes and the hashes disagree.

## How to verify it still holds

`AdminVendorAssetsTest` (every vendored `src`/`href` in the templates is served, its SHA-384
matches its `integrity`, immutable caching, no CDN in the CSP or the templates) and the Playwright
test `panel works with the internet cut off` (every request outside the server is aborted and fails
the test; HTMX and CodeMirror with folding still load).
