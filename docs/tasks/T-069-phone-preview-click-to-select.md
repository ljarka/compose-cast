# T-069 — Click-to-select on the phone preview

Status: done (2026-12-07) · Roadmap: G4 follow-up (owner 2026-12-07) · Depends on: T-048, ADR 0028, ADR 0032 · Module: sdk-android, preview-renderer, server-admin

## Goal
In `/admin`'s visual editor, clicking directly on a component in the phone preview selects that component in the tree and opens its property form. Hovering highlights the component under the cursor with a label, and clicking the same spot again cycles up to its parent container.

## Why
Today the phone preview (`phone.png?node=<path>`) is a one-way static image. Selecting a component requires finding it in the left tree, and every selection click mutates the preview JSON with `PreviewHighlight` (border + padding), misses the renderer's SHA-256 cache, and forces a fresh ~140 ms Robolectric render. Returning measured component bounds alongside the rendered PNG turns the phone preview into an interactive WYSIWYG selector with zero extra render time and eliminates selection-induced re-renders.

## Design
1. **Preview-only node tagging (`server-admin`, `PreviewLayoutTags`):**
   - Before rendering for the visual editor's phone preview, stamp every component node in the screen JSON (never saved) with `modifier.semantics.description = "__cc_node:<path>"` (stripping `semantics.hidden` in the preview copy so RC emits `CoreSemantics`).
   - Repeated items (`repeat.template`) inherit their template node path (`components.2.template.0`), so clicking any repeated row selects the editable template node.
2. **Bounds extraction (`sdk-android` + `preview-renderer`):**
   - Keep all RC player imports inside `sdk-android` (ADR 0002): add a small `@RestrictTo` / internal-friendly public inspection API (or `ScreenDocument` / `RemoteComposePlayer` helper) — wait: `sdk-android` has `explicitApi()`, so expose a small documented `LayoutNodeBounds` + `onLayoutNodes` callback or `extractLayoutNodes` on `ScreenDocument` (using `CoreDocument.getRootLayoutComponent()`, `Component.getLocationInWindow`, `getWidth`, `getHeight`, `CoreSemantics.mContentDescriptionId`).
   - `preview-renderer`'s `Renderer.renderWithLayout(bytes, darkTheme)` captures both the PNG and the list of tagged bounds normalized to viewport `0..411 × 0..914` dp (matching the `<img width="411" height="914">`).
   - `RenderServer` supports `POST /render?layout=true` returning `image/png` plus an `X-Composecast-Layout` header (base64-encoded JSON array `[{"p":"components.0","x":16,"y":24,"w":379,"h":48},...]`) — backwards compatible with existing `POST /render` callers and zero extra render passes.
3. **Caching & endpoint (`server-admin`, `PhonePreview.kt`):**
   - Extend `PhoneRenderer` with a default `render(document, dark): PhoneRenderResult(png, layout)` (so existing test fakes keep compiling) and cache `PhoneRenderResult` in `CachingPhoneRenderer` by SHA-256 + theme.
   - `GET /admin/screens/{id}/phone.png` renders the tagged preview document (without `PreviewHighlight` mutation when layout overlay is active, or keeping `?node=` fallback when no layout is returned).
   - `GET /admin/screens/{id}/phone-layout.json` returns the cached JSON array of hit-test rectangles (with node `type` and `label` enriched from `ScreenTree` if helpful).
4. **Interactive overlay (`server-admin`, `visual.ftl`):**
   - Wrap `#screen-phone-img` in a `position: relative` container with an SVG/HTML overlay synced to `phone-layout.json`.
   - **Selected box:** draw the `#FF2D9B` selection frame client-side when bounds exist for the selected node (falling back to `?node=` server highlight if the renderer didn't return layout).
   - **Hover:** outline the innermost component under the cursor and show a small pill tooltip (`type · path`).
   - **Click:** navigate to `/admin/screens/{id}/visual?node=<path>`. Clicking the same coordinates again cycles to the next enclosing parent container in the hit stack.

## Acceptance criteria
- `preview-renderer` unit test verifies `renderWithLayout` extracts non-empty, in-bounds rectangles for tagged components (including nested containers, text, button, image, card, custom, repeat template).
- `server-admin` unit tests verify `PreviewLayoutTags`, `PhonePreview` caching + `/phone-layout.json` endpoint, and backwards compatibility when a renderer returns no layout.
- Playwright E2E test in `server-admin` clicks a rendered component on the phone preview and verifies the visual editor navigates to and selects that node in the tree and property panel.
- `./scripts/verify.sh` and `./gradlew :server-admin:playwrightTest` are green.

## Docs to update
`docs/admin-editor.md`, `server-admin/AGENTS.md`, `preview-renderer/AGENTS.md`, `sdk-android/AGENTS.md`, `docs/remote-compose.md` (verified `CoreDocument` bounds/semantics fact), `docs/history.md`, `docs/tasks/README.md`, `docs/STATUS.md`.
