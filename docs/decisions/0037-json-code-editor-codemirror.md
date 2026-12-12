# 0037 — JSON code editor: CodeMirror 5 from the CDN over the existing textarea

- Status: Accepted (owner asked for it, 2026-12-03); amended by [0046](0046-vendored-admin-assets.md): the files are vendored in the jar, not loaded from unpkg
- Date: 2026-12-03
- Related: [0012](0012-admin-ui-technology.md), [0028](0028-visual-editor-htmx-server-state.md)

## Context

Screens and custom components are long JSON documents. In a plain `<textarea>` the owner could not
see where a brace closes, fold a section away or copy one component out of it. The admin has no
frontend build (ADR 0012); the tech stack allows a CDN script for interactions HTMX cannot do.

Options: CodeMirror 6 (ES modules only: needs a bundler or many unpinnable imports), Monaco (AMD
loader, several MB, workers), Ace (one file, but its own textarea bridging), **CodeMirror 5** (plain
UMD files, small addons for bracket matching, folding, search; maintained 5.65.x).

## Decision

- CodeMirror **5.65.21** from `unpkg.com`, every file pinned with an SRI hash
  (`templates/admin/_json_editor.ftl`, included by `<@layout.jsonEditor/>`). The admin CSP allows
  `https://unpkg.com` for styles as well as scripts.
- It enhances `<textarea data-code="json">`; the textarea stays in the form and remains the source of
  truth for forms, HTMX (`hx-include`, `hx-trigger="input"`) and other scripts: its `value` property
  reads/writes the editor, each edit is copied into it and fires `input`. No CDN → the plain textarea.
- Tools on top of CodeMirror: Format (`JSON.stringify(…, 2)`), Collapse/Expand all, Select block
  (enclosing object/array, again = parent), Copy block, a breadcrumb of the cursor's JSON path
  (click = select that block; in the visual editor a link opens the component in the tree, and the
  tree's selection opens the code at that node), folded blocks labelled with their `type` / item count.
  The path index is a small JSON scanner in the same file (offsets per value), not a library.
- Used on the visual editor's Code card, the screen JSON page, the component JSON page and revisions
  (read-only). Not in the designer's code tab (driven by `designer.js`).

## Consequences

- Four more pages load ~500 KB (unminified, cached) from unpkg; offline the textarea still works.
- Tests cannot `fill("#json")` (hidden): Playwright sets text with `composeCastEditor.setValue`.
- Upgrading CodeMirror = new version + new hashes for every file (`openssl dgst -sha384 -binary | openssl base64 -A`).

## How to verify it still holds

```bash
./gradlew :server-admin:playwrightTest --tests '*VisualEditorPlaywrightTest.code*'
grep -c 'integrity="sha384-' server-admin/src/main/resources/templates/admin/_json_editor.ftl   # 15
```
