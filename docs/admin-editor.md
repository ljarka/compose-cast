# Admin editor — visual editor, palette, data source wizard, field picker

How the screen-building parts of the admin panel (`server-admin`) work and why. Index of the module:
[server-admin/AGENTS.md](../server-admin/AGENTS.md). Decisions: [ADR 0028](decisions/0028-visual-editor-htmx-server-state.md)
(HTMX, state on the server, forms from descriptors), [ADR 0008](decisions/0008-server-side-data-sources.md)
(data sources and keys stay on the server). Owner's guide: [playbooks/build-screen-in-admin.md](playbooks/build-screen-in-admin.md).

## Decisions

- **Visual editor (T-029 C2, ADR 0028):** the form engine knows only kinds, never components: a
  new component/field is editable without code; a new **custom serializer** needs a case in
  `FormSchema.kind` (today: `Dimension`, `JsonElement`-described ones → JSON value). Values come
  from the component with defaults written out; `parse` leaves unset optional fields out (and an
  optional group nobody filled in, so a required field inside it cannot create it). Component lists
  are never form fields — they are the tree, kept from the stored JSON on save. Saving = the whole
  screen through `ScreenJson.check`, so the visual and JSON editors share one draft and one rule set.
- **Collapsible tree:** every tree row with children gets a ▾/▸ toggle (rendered in `visual.ftl` when
  the next row is deeper; the server model `ScreenTree.rows` stays flat). Collapsing is browser-only
  state: collapsed node paths in `localStorage` (`composecast.tree.collapsed.<screen>`), so it survives
  reloads after every save/navigation without touching the draft. Alt+click toggles the whole subtree;
  "Collapse all" / "Expand all" sit next to `Screen`. The selected node's ancestors are always
  expanded. Paths are index-based, so after a move a different node may inherit a collapsed state —
  harmless, one click away.
- **Component designer (T-057, [ADR 0034](decisions/0034-component-designer.md)):** a separate,
  free-form editor for custom components (`/admin/components/{id}/design`), not the tree editor:
  shapes, pen, texts and tap areas drawn on an artboard in dp, layers, properties, params, SVG icon
  import, undo, auto-save as the draft with the server's check, and the phone image. Each element's
  anchor decides how it follows other phone widths. The design is compiled to the RC JSON body, so
  publishing, the palette and screens work as for hand-written components. New components start as
  a drawing.
- **Designer: Show params** (checkbox next to *Layers*, remembered in `localStorage`): each
  layer lists the params it uses as chips (`usedParams`: `{{params.x}}` in any of its strings);
  on the canvas every visible element that uses a param gets the selection's blue frame
  (`drawParamFrames`, `data-param-frame`). Texts keep their default values. A view setting only:
  nothing is saved. (First version replaced the canvas texts with the names; owner 2026-12-06: the
  layers show the names, the canvas only marks where params are.)
- **Designer: params of the selected layer:** on the Params tab the params the selected layer uses
  (`{{params.x}}` in any of its strings: text, colors, action) get a pink frame
  (`markUsedParams` after every render and property change; no re-render, so typing keeps focus).
- **Color picker** (`window.composeCastColorPicker` in `_layout.ftl`, shared by Settings, the
  visual editor and the designer): HSV area + hue, then optional groups of named values
  (`opts.tokenGroups` = `[{title, tokens: () → [{label, value, color}]}]`, or one group via
  `opts.tokens` + `opts.tokensTitle`; read on every open, picked through `opts.onToken`; `#AARRGGBB`
  swatches converted for CSS), then the Material palette. The designer passes two groups:
  **Params** (its color params as `{{params.x}}`, swatch = the default, checkerboard without one)
  and **Brand** (Primary … Outline as `{{brand.x}}`, swatch in the artboard's Light/Dark tone; the
  phone follows its theme). The visual screen editor also passes the **Brand** group (`#brand-colors`,
  T-071), so screen component/modifier color fields can pick `{{brand.<field>}}` tokens that switch
  automatically with Light/Dark mode. A field holding a token shows its color in the chip.
- **Designer: params buttons** (`withParams`): every property that takes a param has a `{ }`
  button on its left (the color fields have the color picker's *Params* section instead): Text
  lists the text and number params and inserts at the cursor; On tap lists the action params and
  replaces the value. Greyed out (`data-disabled`) while the component has no param of that type;
  `refreshParamPickers` runs with `markUsedParams`, so adding a param enables it. Number fields
  (position, size, …) take no params in a design.
- **Custom components (T-049, ADR 0033):** their own page (**Components**), a JSON editor because the
  body is raw RC JSON (an LLM writes it best; AI chat = T-033). The editor runs the same check as
  publishing (definition, whitelist, trial parse with the live brand) while typing, and shows the
  draft alone with sample args in the phone image plus the JSON to use it. In the visual editor a
  use is a black box: **My components** in the palette adds `{"type": "custom", "component": id,
  "args": {required params: samples}}`. Its form is generated from the component's `params`
  (`FormSchema.customFields`): `component` is a choice of the live components, `args` one text input
  per param with the param's description, type hint and default (`empty = …`; required params are
  marked), a color param gets the color placeholder. Args stay strings, so bindings work and are
  validated like any text. Empty optional args are left out (the default applies); picking another
  component replaces the args with its required samples. An unknown component falls back to `args`
  as a JSON field. Publishing a component builds every live screen with it first: a change that
  breaks a use is refused.
- **Palette (C3):** structural edits are pure functions on the JSON (`Palette`), then the same
  check + save; a refused edit (`IllegalArgumentException`, or an invalid screen such as an
  expandable without content) shows the message and changes nothing. A new component type needs a
  starter in `Palette.starters` and a palette group (`PaletteTest` fails otherwise). The error list
  shows in the tree once the screen has data sources. Renaming a repeat's alias renames
  `{{alias…}}` in its lists (`Bindings.rename`). A new repeat iterates the screen's first data
  source, or without one its first host list (`host.<list>`, T-085) with `{{item.<first field>}}`.
- **Templates (T-030, [ADR 0031](decisions/0031-app-bundle-format.md)):** "Templates" (nav, and
  `/admin` of an app without screens) applies a whole app from `app-templates` as drafts; "Use its
  colors" changes only the brand's colors; "Publish all" publishes the drafts and makes the
  template's home the app's home. Clashing ids need a prefix (screens and navigation renamed).
- **Wizard (T-031):** the probe's limit is the screens' own 2 MB; lists in generated screens are
  capped at 20 items because images are embedded (ADR 0003; SDK-loaded images: T-027). A key in a
  header or in a URL parameter named like a key (`key`, `apikey`, `token`, …) must be
  `{{secret.NAME}}`, otherwise nothing is created. `ApplicationCall.screenId` reads the **path**
  parameter only (Ktor's `parameters` also holds the query).
- **Live preview (T-032, [ADR 0030](decisions/0030-live-draft-previews.md)):** "Preview on phone"
  keeps one preview per user and screen; every save (JSON editor, every visual edit) updates it and
  the phone follows within about a second. Logout ends it.
- **Live (T-047):** the screen form shows `live` as an optional group ("Every ms", generated from
  `Live`); filling it in makes the screen live, clearing it makes it a normal screen again
  (`FormSchemaTest`). Publishing reaches open live connections on their next tick.
- **AI screen assistant (T-062, [ADR 0036](decisions/0036-ai-screen-authoring.md)):** on the
  Screen node, an editor can describe the complete layout. The existing AI client/provider is
  reused. The prompt includes the title and component tree plus available binding names and brand
  colors; source URLs, headers and credentials are deliberately excluded. Only generated title and
  components are merged into the latest server-side screen, then the whole screen is checked by
  `ScreenJson.check` and saved as a draft. The page reloads to refresh the component tree; chat
  state in `sessionStorage` keeps the latest response undoable. Undo is refused if the draft has
  since changed. AI never publishes; invalid output is shown with an "Ask AI to fix" action.
  The prompt spells out the modifier fields with their types (`scroll` is `"vertical"`/`"horizontal"`,
  `custom` takes a modifier too), that colors are hex or `{{brand.<field>}}` (in custom `args`
  only for color params, T-081) and that `{{…}}` is a validated binding, so sample text is written literally;
  `ScreenAiTest` "prompt rules match the screen validation" checks these claims against `ScreenJson.check`.
- **Data sources (T-031 W3):** not a JSON field of the screen form but tree nodes `data.<name>`
  whose form is generated from `DataSource` (`FormSchema.sourceFields`); "Add data source" (name +
  address) and "Delete this data source" are `Palette.addSource` / `deleteSource`. Saving the
  screen form keeps `id`, `data`, `components`, `error` from the stored JSON. Deleting a source that
  components still bind to is refused by the normal check.
- **JSON-value fields** (`FormSchema.Kind.JsonValue`: repeat Items, params, lookups, headers):
  real JSON (object, array, quoted string, number, `true`/`false`/`null`) is kept; anything else
  is the text typed. `Json.parseToJsonElement` accepts bare words (`products.items`) as unquoted
  literals, which no serializer reads as a string: such a word is saved as a string.
- **Autosave errors:** a refused save (422) shows the server's problems from the returned page
  (`Not saved: components[0].items: …`), not only "Invalid value".
- **Repeat Items picker:** a repeat's Items (when not a zip object) is an `<input list>` whose
  `<datalist>` loads after the form (`hx-trigger="load"`, `GET …/visual/lists?node=`,
  `_lists.ftl`): `DataFields.lists` = every list among the field picker's fields (sources probed
  like the picker; an outer repeat's item lists too), braces removed. Loaded separately so a slow
  source never delays the form; typing a path stays possible. A field picker chip clicked while
  Items has the focus replaces its value with the path, without `{{ }}`.
- **Field picker (T-031 W3):** `GET …/visual/fields?node=` (HTMX fragment `_fields.ftl`):
  `DataFields` probes each source with `ApiProbe` (params → their defaults, secrets from env) and
  lists `{{source.path}}` with samples (objects 3 levels deep, lists as one entry, max 80); inside a
  repeat's `template` the alias' fields of the first item come first (`{{item.name}}`, `{{$index}}`;
  zipped items list their keys). A chip inserts its binding at the cursor of the last focused text
  field of the property form — about 15 lines of inline vanilla JS in `visual.ftl` (the tech stack
  allows small JS islands; no library). Probed on demand (button), not on every page view.

- **Phone frame (T-048, [ADR 0032](decisions/0032-phone-preview-rendered-by-robolectric.md)):**
  beside the tree and form, `<img src="…/phone.png">` = the saved draft (else live) rendered to RC by
  `ScreenPublishing.document` and drawn by the `preview-renderer` service (real player). Only when
  the renderer is configured (on by default in Docker since ADR 0059; `COMPOSECAST_PREVIEW_RENDERER=0`
  turns it off). Errors (data source down, renderer down: the message names both fixes) are an SVG
  message in the frame. Measured: edit saved → new image 0.14 s.
- **App chrome in the phone frame (T-088, ADR 0061):** the toolbar and bottom navigation the app
  draws natively are not in the RC document, so the PNG never has them; `#phone-topbar` and
  `#phone-tabs` draw them in HTML, pinned to the top and bottom of the scrolling frame, from
  `…/phone-chrome.json` (title, back arrow or X unless the screen is a tab's first screen or the home
  screen, the screen's actions, the tabs with this screen's tab selected) after every save. Icons are
  the SDK's vectors (`chrome-icons.json`). The interactive (Wasm) preview has the same bars; its
  player gets the phone's height minus them and restarts when a save shows or hides one. The
  screens list's thumbnails are small phones with the same bars (`thumbChrome`).
- **Selection frame on the phone:** with a component selected, the image is
  `phone.png?node=<path>` and `PreviewHighlight` frames that component with a 3 dp `#FF2D9B` border
  in the JSON rendered for this image only (never saved). RC paints a border under the content
  ([fact 17](remote-compose.md)), so the frame also adds 3 dp padding: fixed/fill-sized components
  keep their place, content-sized ones grow 6 dp in the preview; buttons and cards without explicit
  padding keep their built-in padding (an explicit one would replace it). Chosen over a
  Photoshop-style "hide layer" eye: in a flow layout hiding reflows everything, and it would be a
  second "hide" next to the real `modifier.visibility`. The theme switch and autosave keep the
  `node=` parameter (`data-preview-query` on the image).

  A `repeat` has no modifier (it expands in place into its parent; framing it made the screen
  invalid: "Cannot build this screen"), so its items are wrapped, in the preview only, in a
  container of the parent's direction with the parent's spacing and alignment (column: `fill`
  width; row; box) that gets the frame; in a grid or flow each template item is framed instead.
- **Click-to-select on the phone preview (T-069):** `GET /admin/screens/{id}/phone-layout.json`
  tags a preview-only copy of the screen with `PreviewLayoutTags` (`__cc_node:<path>` in
  `modifier.semantics.description`, never saved), asks `preview-renderer` (`POST /render?format=json`,
  cached in `CachingPhoneRenderer` by SHA-256 + theme), and returns the measured pixel rectangles in
  pre-order. `visual.ftl` overlays `#phone-overlay` on the phone image: hovering outlines the
  innermost component under the cursor with a `type · path` tooltip; clicking selects that node
  (flushing unsaved form edits first), and clicking the same spot again cycles up to its enclosing
  container. Older renderers without `format=json` return an empty node list and fall back to the
  static image.
- **Undo / Redo & delete safety (T-070):** `DraftUndoHistory` keeps a bounded per-screen undo/redo
  stack (last 20 `(json, node)` snapshots, in memory) recorded on every visual edit, autosave, JSON
  draft save, and AI screen apply, and cleared on publish or draft revert. `POST …/visual/undo` and
  `POST …/visual/redo` restore both the draft (discarding it when it matches `liveJson`) and the
  previous node selection; autosave updates the toolbar buttons via `X-Composecast-Can-Undo`/`Redo`
  headers. Global `Ctrl+Z`/`Cmd+Z` and `Ctrl+Shift+Z`/`Cmd+Shift+Z`/`Ctrl+Y` work outside form
  inputs and CodeMirror; Delete buttons in the `⋯` menu prompt for confirmation (`data-confirm`).
- **JSON code editor ([ADR 0037](decisions/0037-json-code-editor-codemirror.md)):** every
  `<textarea data-code="json">` + `<@layout.jsonEditor/>` becomes CodeMirror 5 (vendored, SRI; ADR 0046). The
  textarea stays the form field: its `value` property is redirected to the editor and edits fire
  `input`, so HTMX validation, autosave (`jsonTextarea.value = saved`) and the AI scripts work
  unchanged. The breadcrumb, Select block and fold labels come from `indexJson` (offsets of every
  value by path); `data-code-select` (the tree's node) places the cursor, `data-tree-link` adds
  "Open … in the tree". Invalid JSON: Format refuses with the parser's message, the breadcrumb says so.
  In the visual editor the Code card is a `<details>`, collapsed by default (owner: not needed all the
  time); open/closed is remembered in `localStorage` (`composecast.codeOpen`, stored on the click too,
  since `toggle` is async), and it opens for `#json-editor` or when the problems list has errors. The
  top Publish button submits the form even when it is collapsed. Placing the cursor on the tree's
  node scrolls only the editor (`setCursor(…, {scroll:false})` + `scrollTo`): CodeMirror's own
  `scrollIntoView` also scrolled the window, so every tree click jumped the page to the code.

## Tests

`DataFieldsTest` (picker scopes with real samples, source nodes add/edit/delete over HTTP, the
fragment). `AdminTestHost` (temp database + routes on the Ktor test host, `loginAs(role)`). `AdminPanelTest`
(redirect without session, env admin login + cookie attributes, logout, wrong password/unknown
email, viewer 403 / editor allowed on every mutating route found in the routing tree, HTTPS
message, `allowHttp`, HTML escaping, bootstrap rules). `ScreenPagesTest` (list + statuses, create,
invalid edit → problems with paths and nothing saved, canonical draft leaves `live()` unchanged,
validate fragment, editor vs. viewer page, no textarea breakout, publish + who + draft cleared,
invalid/failed publish changes nothing, rollback + revision page, preview QR + nothing saved). `WizardScreensTest` (generated screens render with the 3 fixture APIs' data via `composeCast` + fake loaders),
`WizardPagesTest` (probe page, create → drafts + visual editor, raw keys refused, no list / HTTP 404
explained; the test host's `apiResponses` fake the probe). `ApiShapeTest` (3 fixture APIs in `src/test/resources/fixtures/apis/`), `ApiProbeTest` (fake DNS + HTTP:
private hosts and private redirects never contacted). `PaletteTest` (starters valid, edits keep the selection, nesting, repeat needs data or a host list).
`ScreenAiTest` (server-owned config is omitted from the prompt and preserved on save; validation,
draft-only behavior, and guarded undo). `VisualEditorPlaywrightTest` covers AI generation,
component-tree refresh and undo in Chromium.
`BuildFromEmptyTest` (**acceptance**: the weather app's `main` — `src/test/resources/fixtures/weather-main.json`
from ljarka/weather-app `f0f729b` — and every demo screen built from empty over HTTP with only
New screen, forms and palette operations, byte-identical). `FormSchemaTest` (all component types known, no unexpected JSON-value fields, every component of
`examples/demo` → form values → back unchanged). `VisualPagesTest` (tree, selected form, save one
node, path-named errors keep the input, screen fields, action type switch, viewers disabled, every
node of every demo screen opens and saves unchanged). `SettingsPagesTest` (save brand +
app keys, no logo field (ADR 0045), field-named errors keep the input, failed rebuild saves nothing,
admin-only). The host's fake `publishing`
writes straight to the store (`failWith` simulates a build failure).

## Looking at a page

No browser tool needed (2026-11-23): run admin mode, fetch the page with the
session cookie and let headless Chrome draw it (the CSS is inline; HTMX is served by the panel):

```bash
curl -s -b jar "localhost:8095/admin/screens/main/visual?node=components.0" > page.html
"/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" --headless=new --disable-gpu \
  --hide-scrollbars --window-size=1280,1300 --screenshot=page.png "file://$PWD/page.html"
```

An HTMX fragment (e.g. the field picker) is not in the saved page: fetch it with curl as well and
put it into the page's placeholder (`<div id="data-fields">`) before the screenshot. Clicks and
scripts cannot be exercised this way.
