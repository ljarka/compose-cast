# Screen JSON format

The source format of a screen (`ScreenDefinition`, [ADR 0015](decisions/0015-screen-model-is-the-product.md)):
`screens/<id>.json` in a data directory ([ADR 0011](decisions/0011-admin-storage-format.md)), the JSON export of
DSL screens, and later what the admin panel edits. Defined in `protocol` (`Screen.kt`, `Component.kt`,
`ComponentOptions.kt`, `Layout.kt`, `Binding.kt`), validated by `ScreenValidation.kt`.

## Basics

One screen per file, named `<id>.json`. Discriminator `"type"`; defaults (`title` = id,
`style` = `body`, `spacer.height` = 8, `expandable.expanded` = false, empty `params`) may be omitted and are not encoded.
Strict: unknown keys/types fail with the source and the JSON path.

```json
{ "id": "main", "title": "Home", "components": [
    { "type": "text", "text": "Welcome", "style": "h1" },
    { "type": "image", "url": "https://picsum.photos/400/200", "alt": "Hero" },
    { "type": "spacer", "height": 16 },
    { "type": "expandable", "title": "Details", "content": [{ "type": "text", "text": "More info" }] },
    { "type": "button", "label": "Open", "action": { "type": "navigate", "screen": "movie", "params": { "id": "42" } } }
] }
```
Actions: `navigate` (screen, params), `open_url` (url), `reload`, `track` (event, params),
`custom` (payload), and on-device visibility actions `toggle` (target), `show` (target), `hide` (target).
Full examples: `examples/demo/screens/`; cases: `ScreenJsonTest`.

Screen `padding` (owner, 2026-12-03): dp between the screen's edges and its components, a number or
`{start, top, end, bottom}` like `modifier.padding`; **absent = 0**, the components reach the edges.
Edited in the visual editor's Screen form. Until 2026-12-03 the renderer always added 16 dp; the
bundled demo screens and templates now say `"padding": 16` to keep their look.

### Containers and modifiers (T-012, [ADR 0020](decisions/0020-component-tree-and-modifiers.md))

```json
{ "type": "row", "spacing": 12, "horizontalArrangement": "spaceBetween", "verticalAlignment": "center",
  "children": [
    { "type": "column", "spacing": 8, "children": [ … ],
      "modifier": { "weight": 1, "padding": 12, "background": "#FFFFFF", "cornerRadius": 16,
                    "border": { "width": 1, "color": "#D0C8DC" }, "action": { "type": "navigate", "screen": "detail" } } },
    { "type": "box", "horizontalAlignment": "center", "verticalAlignment": "center", "children": [ … ],
      "modifier": { "width": 48, "height": 48, "shape": "circle", "background": "#03DAC6" } }
] }
```
- `column` (`horizontalAlignment`, `verticalArrangement`, `spacing`), `row` (`horizontalArrangement`,
  `verticalAlignment`, `spacing`), `box` (`horizontalAlignment`, `verticalAlignment`); alignment
  `start|center|end`, arrangement also `spaceBetween|spaceAround|spaceEvenly` (`start` = top).
- `modifier` on every component except `repeat`: `padding` (number or `{start,top,end,bottom}`),
  `width`/`height` (dp, `"fill"`, `"wrap"`), `weight` (direct children of row/column only),
  `background`, `gradient` (`{colors: [2..4 colors], angle: 90, kind: "linear"|"radial"}`, T-018),
  `cornerRadius` **or** `shape: "circle"`, `border {width=1, color}`, `action`.
  Gestures (T-019, ADR 0055): `longPressAction`, `doubleTapAction` (any action, like `action`; the
  first tap of a double tap still runs `action`), `haptic` (`click`, `longPress`, `contextClick`,
  `confirm`, `reject`, `toggleOn`, `toggleOff`, `tick`, `dragStart`: fired with every gesture
  action), `sound` (`click`, `pop`, `success`, `error`) and `particles` (`confetti`, thrown from the touched spot), both
  fired like `haptic` (T-108, [ADR 0073](decisions/0073-sounds-and-particles-answer-a-gesture.md)): no sound on a muted
  phone, no particles with animations turned off; `ripple: false` (no touch ripple). Effects, painted only (layout and touch area stay):
  `alpha` (`0..1`), `rotation` (degrees, clockwise, around the center), `scale` (`> 0`, around the
  center), `translate {x, y}` and `offset {x, y}` (dp, they add up), `zIndex` (paint order among
  siblings, whole numbers). `tilt {shift, turn}` (T-107, [ADR 0072](decisions/0072-tilt-follows-the-phone.md)) follows the
  tilt of the phone: `shift` (dp, ±200) moves the component towards the lower edge, `turn` (degrees, ±45) turns it like a
  card in the hand; negative values reverse the direction. Different shifts on layers of a `box` give depth. Still in
  `/play` and previews. Alpha/rotation/scale/`tilt.turn` need Android 10+ and cannot be used on a component inside
  another one that has any of them.
  Unordered box model: size includes padding; background/gradient/border/clip cover the whole size; no margin.
- Defaults: children of a column/the screen fill the width, children of a row or a `box`/`fitBox` wrap
  (so a box's `horizontalAlignment` moves them; until 2026-12-21 box children filled the width); `spacer.height`
  is space along the parent's direction. Max nesting depth 32. Cases: `LayoutTest`.
- Styling & composite components (T-013):
  - `text`: optional `color`, `fontWeight` (`thin`…`black`), `fontSize` (sp), `textAlign` (`start|center|end|left|right|justify`), `maxLines`, `overflow` (`clip|visible|ellipsis|startEllipsis|middleEllipsis`), `marquee` (`false`).
  - `image`: optional `contentScale` (`fit|crop|fillBounds|fillWidth|fillHeight|inside|none`), `alpha` (`0..1`), `aspectRatio` (`width/height`).
  - `icon`: `url`, `alt`, `size` (dp, default 24); `divider`: `thickness` (dp, default 1), `color`.
  - `card`: `children`, `spacing` (default 0); defaults to 16 dp padding, 12 dp corner radius, surface background.
  - `button`: `variant` (`filled|outlined|text|expressive`), optional leading `icon` URL. `expressive` = filled colors on a pill that morphs into a rounded square while pressed (Material 3 Expressive), no ripple; `modifier.background` colors it, `cornerRadius` does not apply.
- Collections & scroll (T-014):
  - `modifier.scroll`: `"vertical"` | `"horizontal"` on containers.
  - `flow`: `children`, `horizontalAlignment`, `verticalAlignment`, `maxItemsInEachRow`, `maxLines`.
  - `grid`: `columns` (1..12), `children`, `spacing` (equal-width cells).
  - `carousel` (T-106, [ADR 0071](decisions/0071-carousel-that-rests-on-pages.md)): `children`, one page each, swiped
    sideways and always stopping on a page. `pageFraction` (0.7..1, default 1: the part of the carousel's width a page takes;
    below 1 the next page peeks in), `spacing` (dp between pages, default 8), `indicator` (default `true`: dots below, a
    bar for more than 12 pages), `color` of the active dot (default brand primary). As high as its highest page. A
    page cannot have `showIf` or `visibility`, nor come from a `repeat` over a host list; put conditions inside the page.
    Do not put a `slider` or a sideways scroll in a page: they would move together. In `/play` and the interactive
    preview it scrolls freely, without stopping on a page.
- `include` (T-109, [ADR 0074](decisions/0074-include-a-screen-in-other-screens.md)): `screen` (id of another screen of the
  app) and `params` (strings, `{{ }}` allowed, for that screen's `params`). The server puts that screen's components here,
  in a column with this component's `modifier`; its title, toolbar, `padding` and `live` are left out. It loads its own
  `data` and shows its own `error`; without one, a failure is a failure of the including screen. Works in a `repeat`, a row
  or another included screen. A `values`, `host` or `plurals` name used in both screens is one and must be declared alike.
  Refused when the server starts or on publish: an unknown screen, a screen that includes itself in the end, a missing or
  unknown param, two text fields with one name. The panel's previews show the **published** version of the included screen.
- Adaptive layouts & constraints (T-015):
  - `fitBox`: `children`, `horizontalAlignment`, `verticalAlignment` (picks first child that fits).
  - `row` / `column`: `collapsible: true` + child `modifier.collapsePriority` (lower drops first).
  - `modifier`: `minWidth`, `maxWidth`, `minHeight`, `maxHeight` (dp), `fillFraction` (`(0, 1]`).
- Accessibility semantics (T-016):
  - `modifier.semantics`: `{description, role (button|checkbox|switch|radioButton|tab|image|dropdownList|picker|carousel), stateDescription, hidden, enabled}`.
  - `ScreenDefinition.warnings()`: non-fatal warnings (e.g. clickable image/icon without `alt` or `semantics.description`), surfaced in `/screens/{id}/debug`.
- Animated on-device visibility:
  - `modifier.visibility`: `{id, hidden (default false), transition (fade|slideTop|slideBottom|slideLeft|slideRight|none), durationMs (50..5000, default 300)}`.
  - Controlled locally with zero network round trips by `toggle`, `show`, or `hide` actions targeting `id`. Multiple components may share one `id`.
- Conditional device visibility (T-020, [ADR 0054](decisions/0054-device-dynamic-values.md)):
  - `modifier.showIf`: `{windowWidthAtLeast, windowWidthBelow, windowHeightAtLeast, windowHeightBelow, apiLevelAtLeast, host, hostAtLeast, hostBelow}` (at least one set; all set conditions are ANDed). `host` names a `float` host variable (or a host list's `<list>__count`, T-085) compared with `hostAtLeast`/`hostBelow`: the app shows or hides the component in place. Window bounds are dp (`1..10000`); `apiLevelAtLeast` is the RC player document API level (`1..100`, currently 8 on alpha25). Evaluated locally on the device (and combined with `modifier.visibility` when both are present).
- Per-field light/dark themed colors (T-020, [ADR 0054](decisions/0054-device-dynamic-values.md)):
  - Every screen color field (`text.color`, `modifier.background`, `border.color`, `gradient.colors`, `divider.color`, control/chart/gauge/slider/stepper colors) accepts `#RRGGBB`, `#AARRGGBB`, `{{brand.<field>}}`, or `{ "light": "#RRGGBB", "dark": "#RRGGBB" }` (switched live on the device via RC `ColorTheme`).
- On-device dynamic values & formatted numbers (T-020, [ADR 0054](decisions/0054-device-dynamic-values.md)):
  - `{{device.now}}` (`HH:mm`), `{{device.now | date:'<pattern>'}}` (tokens `yyyy yy MM M dd d HH H hh h mm ss`; literals `:-./, `), `{{device.now | countdown:'<ISO-8601>'[:'<format>']}}` (default `%dd %H:%M:%S`, fields `%d %H %M %S %%`), `{{device.windowWidth | round}}`, `{{device.windowHeight | round}}`, `{{device.apiLevel | round}}`. Evaluated locally by the RC player with zero network requests.
  - `number` filter: `{{x | number[:decimals[:'us'|'eu'|'space']]}}` (0..4 decimals, 3-digit grouping: `us` `1,234.50`, `eu` `1.234,50`, `space` `1 234,50`). Works on `values.*`, `host.*` (float), `device.*` numbers (via RC `TextFromFloat`), and server-bound numbers.
  - `plurals` and the `plural` filter (T-103, [ADR 0075](decisions/0075-plural-forms-picked-on-the-device.md)): the forms of a word are declared once for the screen, and `{{x | plural:<name>}}` is the form that fits the number, only the word:
    `"plurals": { "kontakty": { "language": "pl", "one": "kontakt", "few": "kontakty", "many": "kontaktów" } }` with `"{{host.contacts__count | round}} {{host.contacts__count | plural:kontakty}}"` → `1 kontakt`, `3 kontakty`, `5 kontaktów`. Works on `values.*`, float `host.*` (also `<list>__count`; the phone picks the form again when the value changes) and server-bound numbers. Each language needs exactly its CLDR forms:
    - 1: `ja zh ko vi th id ms`; 2 (one, other): `en de nl sv da nb nn no fi et it es ca gl eu pt-PT hu bg el tr az sq ka kk uz`, `fr pt hy hi bn fa` (0 counts as one), `is mk` (21 counts as one);
    - 3: `pl ru uk be` (one, few, many), `hr sr bs cs sk ro lt` (one, few, other), `lv` (zero, one, other), `he` (one, two, other); 4: `sl` (one, two, few, other); 6: `ar` (zero, one, two, few, many, other).
    - A region is accepted (`pl-PL`). A missing or extra form is refused with the forms the language needs. The number is rounded and its sign ignored, so `plural` does not combine with `round` or `number` in one `{{ }}`. It is for whole counts: fractions ("1,5 kontaktu") have no form of their own. A form is plain text, without `{{ }}`.

### Live screens (T-047, [ADR 0029](decisions/0029-live-screens-websocket-data-updates.md))

```json
{ "id": "ops", "live": { "everyMs": 1000 }, "data": { "m": { "url": "https://…/metrics", "cacheSeconds": 0 } },
  "components": [{ "type": "gauge", "value": "{{m.cpu}}", "label": "{{m.cpu}}%" }] }
```
- `live` (optional; default `everyMs` 1000, allowed 100..3600000): the server renders the screen
  again every `everyMs` and pushes what changed to apps over `/screens/{id}/live`. Without `live`
  the screen is served exactly as before. Data sources still use their `cacheSeconds` — set it
  at or below `everyMs` (0 = fetch every time) or the values only change when the cache expires.

### Dashboard components (T-047, [ADR 0029](decisions/0029-live-screens-websocket-data-updates.md))

Drawn on a Remote Compose canvas; meant for (live) dashboards. The `value` of `gauge`, `progress`, `rating`, `kpi`
and `donut` segments is a JSON number (`82`), a string (`"82"`) or a `{{binding}}` (`"{{metrics.cpu}}"`); it is stored
as a string, so a saved screen shows `"82"` (T-081). `values` of charts and sparklines may be an array of numbers.

```json
{ "type": "gauge", "value": "{{metrics.cpu}}", "min": 0, "max": 100, "label": "{{metrics.cpu | round}}%",
  "color": "#6200EE", "trackColor": "#D0C8DC", "size": 120, "thickness": 12 },
{ "type": "sparkline", "values": "{{metrics.history}}", "min": 0, "max": 200, "color": "#6200EE",
  "height": 64, "thickness": 2 },
{ "type": "kpi", "value": "1,284", "label": "Requests / s", "caption": "+4% vs last hour", "color": "#2B8A3E" }
```
- `gauge`: ring filled from 12 o'clock to `value` within `min`..`max` (defaults 0..100; clamped),
  `label` centered inside. `value` is one number after binding (`42` or `"42"`, not `"42%"`); a literal
  that is not a number is an error. `size` (dp, default 120) square unless `modifier` sizes it;
  `thickness` (dp, default 12) < `size / 2`. Colors default to the brand primary / outline color.
- `sparkline`: line through `values`, full width × `height` dp, `thickness` dp (default 2). `values` is a list of numbers
  (`"3, 5, 2, 8"`) or binds a JSON array of numbers (`"{{m.history}}"`); a literal needs ≥ 2
  numbers. Vertical range `min`..`max`, or the values' own range when not given.
- `kpi`: small `label`, big bold `value`, small `caption` (empty ones are not shown); full width.
- `donut` (T-096): a ring of 1..12 `segments` (`{value, color}`), each an arc sized by its share, from
  12 o'clock clockwise with a gap between neighbors. With `total` an arc is `value / total` of the
  ring (a sum above `total` shares the whole ring); without it `value / sum`. Values are numbers or
  bindings; `{{values.x}}`/`{{host.x}}` are evaluated **on the device**, so the ring follows a
  `slider`/`stepper` with no round trip. Middle: the rounded sum + `unit` when `showTotal`, else
  `label`; `caption` below; both in `labelColor` (default brand text). `frameColor` adds thin rings
  outside and inside the arcs (then `trackColor`, under the arcs, is drawn only when set; without
  a frame the track defaults to the outline color). `size` (dp, default 160), `thickness` (dp,
  default 12, < `size / 2`).
  ```json
  { "type": "donut", "total": 100, "showTotal": true, "unit": "%", "caption": "Alokacji",
    "labelColor": "#1E9E4A", "frameColor": "#F2F4F7", "size": 236, "thickness": 9,
    "segments": [ { "value": "{{values.etf1}}", "color": "#FFB800" },
                  { "value": "{{values.etf2}}", "color": "#EB6E00" } ] }
  ```

### Charts and indicators (T-018)

Drawn on a Remote Compose canvas, sized from the component's width, so they scale with the screen.

```json
{ "type": "progress", "value": "{{upload.percent}}", "min": 0, "max": 100, "color": "#6200EE",
  "trackColor": "#D0C8DC", "height": 8 },
{ "type": "chart", "kind": "bar", "values": "{{w.hourly}}", "labels": ["0h", "6h", "12h", "18h"],
  "min": 0, "max": 30, "color": "{{brand.primaryColor}}", "height": 160 },
{ "type": "rating", "value": "4.5", "max": 5, "size": 20, "color": "#F59F00", "trackColor": "#D0C8DC" }
```
- `progress`: horizontal bar filled to `value` within `min`..`max` (defaults 0..100; clamped),
  full width × `height` dp, rounded. `value` follows the `gauge` rules (one number after binding,
  animates on live screens); 0 draws only the track. For a ring, use `gauge`. Colors default to
  the brand primary / outline color.
- `chart`: `kind` = `"bar"` (default) or `"area"`, full width × `height` dp (default 160). `values`
  parses like `sparkline` (`NumberList`, ≥ 2 numbers, normalized on the server into one float array
  so live updates replace it by id). Optional `labels` renders a row of muted texts below the
  canvas, evenly sampled to at most 6 labels (24 labels → every 4th). For a line chart, use
  `sparkline`.
- `rating`: `max` (1..10, default 5) 5-point stars of `size` dp (default 20), supporting fractional
  fills (e.g. `"4.5"` half star via clip rect). Colors default to brand primary / outline.
- `modifier.gradient`: `{ "colors": ["#3B5BDB", "{{brand.primaryColor}}"], "angle": 90, "kind": "linear" }`
  (2–4 colors; `kind`: `"linear"` with `angle` degrees where 0 = left→right, 90 = top→bottom, or
  `"radial"` from center to farthest corner). Brand color tokens switch live in Light/Dark mode.
  Paints inside the component's clip shape under its children.

### 3D models (T-105, [ADR 0070](decisions/0070-3d-models-from-glb-files.md))

```json
{ "type": "model3d", "url": "https://example.com/chair.glb", "alt": "Oak chair", "rotation": "{{values.turn}}",
  "modifier": { "height": 320 } },
{ "type": "slider", "controls": "turn" }
```
- `url`: a **`.glb`** file (binary glTF 2.0) of at most 20 MB, or `/media/<id>` of a stored one (5 MB). The server
  reads it and puts its triangles and textures into the document; the app needs no 3D library.
- `rotation`: degrees around the vertical axis, a number (`90` or `"90"`) or a binding. At 0, the default, the front
  of the model faces the user; more turns it to the right. `{{values.x}}` and `{{host.x}}` turn it on the device.
- `dragToRotate`: `false` = a sideways drag does not turn the model (it does by default). A vertical drag scrolls the
  page and a tap still runs `modifier.action`.
- `alt`: what screen readers say, and what is shown when the file cannot be (the server log has the reason).
- The whole model is always in view, full width × 240 dp unless the modifier says otherwise, on a transparent
  background.
- **How big:** up to **20,000 triangles** turn smoothly. A model with more gets a warning in the server log, one with
  more than 50,000 is not shown: simplify it, e.g. with Blender's Decimate modifier. Textures are scaled down to
  1024 px and share the document's 18 MB of bitmaps with the images. The triangles are part of the document
  (20,000 ≈ 0.7 MB), so keep models off screens that must open fast.
- **Shown:** meshes in their default pose, base color and its texture, transparency, `KHR_materials_unlit`, a
  highlight from the roughness. **Left out:** animations, morph targets, vertex colors, emissive, normal and metallic
  maps, the file's cameras and lights. **Not readable:** Draco or meshopt compression, KTX2, WebP or AVIF textures,
  data in separate files.
- A model that turns by itself (a value with `animate`) runs at about 8 frames a second after 3 seconds: the player
  slows down every endless animation.
- Needs a player with RC `1.0.0-alpha25` or newer; older apps receive HTTP `426`, as with `textField`.

### On-device stateful controls (T-017)

Switch locally on the device via `StateLayout` with zero server round-trips. Optional `controls`
names a `screen.values` float so dynamic texts (`{{values.x}}`) and `Action.Event` observe the
current value (`0`/`1` for switch/checkbox, `0..N-1` for tabs/radioGroup/segmented):

```json
{ "type": "tabs", "selected": 0, "controls": "tab", "tabs": [
  { "label": "Overview", "children": [{ "type": "text", "text": "…" }] },
  { "label": "Specs", "children": [{ "type": "text", "text": "…" }] } ] },
{ "type": "switch", "label": "Push notifications", "checked": true, "controls": "alerts", "color": "#6200EE" },
{ "type": "checkbox", "label": "Accept terms", "checked": false },
{ "type": "radioGroup", "options": ["Standard", "Express"], "selected": 1 },
{ "type": "segmented", "options": ["Day", "Week", "Month"], "selected": 1, "controls": "period" }
```
- `tabs`: 2..8 items (`{label, children}`), `selected` (0-based, default 0), optional `controls`.
- `switch` / `checkbox`: non-blank `label`, `checked` (default `false`), optional `controls`, `color`.
- `radioGroup` / `segmented`: 2..8 non-blank `options`, `selected` (0-based, default 0), optional `controls`, `color`.

### On-device screen values & sliders

Reactive numeric values that live on the phone (no server round-trip): declared in screen-level
`values`, written by `slider`, and read via `{{values.<name>}}` (optional `| round[:0..4]`) in
`gauge.value`, `gauge.label`, `text.text` and `kpi` fields.

```json
{ "id": "interactive",
  "values": { "volume": { "default": "40", "min": 0, "max": 100 } },
  "components": [
    { "type": "gauge", "value": "{{values.volume}}", "label": "{{values.volume | round}}%" },
    { "type": "slider", "controls": "volume", "step": 5 }
  ] }
```
- `values.<name>`: `{ "default": "0", "min": 0, "max": 100, "animate": { "durationMs": 2000, "mode": "once|loop|pingPong", "easing": "linear|easeInOut" } }`
  (`default` may be a number or a server `{{binding}}`, e.g. `"{{device.volume}}"`; `animate` drives the value automatically on the phone via RC `animationTime()`).
- `slider`: `{ "type": "slider", "controls": "<name>", "step": 5, "color": "#...", "trackColor": "#..." }`.
  At most one slider per value (and not on an animated value); optional `step` snaps to evenly spaced notches with haptic ticks.
- `stepper`: `{ "type": "stepper", "controls": "<name>", "step": 1, "text": "{{values.qty}} pcs", "color": "#..." }`.
  Minus and plus buttons around the number: each click moves the value by `step` (default 1),
  kept within its `min..max`; a button fades at its end of the range. `text` replaces the number
  (by default the value with as many decimals as `step` has). Not on an animated value or one a
  slider controls.
- `buttonGroup`: `{ "type": "buttonGroup", "spacing": 8, "children": [ { "type": "button", … }, … ] }`
- `textField` (T-021, [ADR 0056](decisions/0056-text-input-and-rc-version-gate.md), requires RC `1.0.0-alpha25`):
  `{ "type": "textField", "name": "q", "value": "{{params.q}}", "placeholder": "Search…", "keyboard": "text|number|decimal|email|phone|uri|password", "imeAction": "done|search|go|send|next|default", "multiLine": false, "maxLength": 80, "filter": "none|digits|decimal|alphanumeric", "capitalization": "none|characters|words|sentences", "autoCorrect": false, "commitOnDone": false }`.
  Backed by a named RC string (`input:<name>`); sibling texts and action params/payloads/args may bind `{{inputs.<name>}}` (resolved on the device). Older players (`X-Composecast-Player-Version < 1.0.0-alpha25`) receive HTTP `426`.
  2..5 `button`s only, sharing the full width (their own `width`/`weight` are ignored); the pressed
  one grows by 24 dp taken from its neighbors (Material 3 Expressive button group; with
  `variant: expressive` the pressed one also morphs into a rounded square).
- `gauge` / `progress` `segments` (1..24, default 1): split the ring or bar into that many parts with
  gaps, filled one after another (`"3 of 5"` steps). Bound to a screen value, a segmented one fills
  each step in with a short animation.

### Host variables & app events (T-068, [ADR 0042](decisions/0042-mixed-apps-host-variables-and-events.md))

Values owned by the **native host app** and updated in place on the shown document without a
network refetch (`ComposeCastHostState` in `sdk-android`):

```json
{ "id": "host",
  "host": {
    "cartCount": { "type": "float", "default": "0" },
    "userName": { "default": "Guest" }
  },
  "components": [
    { "type": "text", "text": "Hello, {{host.userName}} ({{host.cartCount | round}})" },
    { "type": "button", "label": "Open cart",
      "action": { "type": "event", "name": "openCart", "args": { "from": "host" }, "value": "{{host.cartCount}}" } }
  ] }
```
- `host.<name>`: `{ "type": "text" | "float", "default": "" }` (`type` defaults to `"text"`). Read via
  `{{host.<name>}}` (optional `| round[:0..4]` for `"float"`) in `text.text`, `gauge.value`/`label`,
  and `kpi` fields; unknown `host.<name>` is rejected at validation time with the JSON path.
- `event` action: `{ "type": "event", "name": "<name>", "args": { "k": "v" }, "value": "{{host.x}}" }`.
  Apps without native code for it (Preview, no-code apps, `/play`) send it to the app's webhook, which may
  answer with the next action (T-099, [ADR 0067](decisions/0067-app-events-to-a-webhook.md)).
  Wire form `event:<name>?k=v` (ignored by older apps). Optional `value` binds a single `{{host.x}}`
  or `{{values.x}}` expression and delivers its current on-device value to `onActionValue`.
  Full example: `examples/demo/screens/host.json`.

### Host lists: lists of on-device data (T-085, [ADR 0057](decisions/0057-host-lists-for-on-device-data.md))

Items the app owns (contacts in its database) shown by a server-driven `repeat`; no item value
reaches the server:

```json
"host": { "contacts": { "type": "list", "fields": ["name", "phone"], "size": 200 } },
"components": [ { "type": "repeat", "items": "host.contacts", "as": "c",
  "empty": [ { "type": "text", "text": "No contacts yet" } ],
  "template": [ { "type": "text", "text": "{{c.name}} · {{c.phone}}",
    "modifier": { "action": { "type": "event", "name": "open", "args": { "i": "{{$index}}" } } } } ] } ]
```
- `type: "list"`: `fields` (names like other bindings, unique, at least one) and `size` (rows in the
  document, `1..200`; no `default`). Expands to text host variables `<list>_<i>_<field>` and a float
  `<list>__count` (readable as `{{host.<list>__count | round}}`, usable in `showIf.host`).
- `repeat` over `"host.<list>"` renders `size` rows; row `i` shows while `count > i`, and `empty`
  shows while `count < 1`. In the template, `{{<alias>.<field>}}` (declared fields only, **no
  filters**) and `{{$index}}`. List fields are not allowed in actions: pass `{{$index}}`. `limit`,
  `{{host.<list>}}` outside a repeat, and a `showIf.host` on a row are errors.
- The app fills it with `ComposeCastHostState.setList(name, items)`; example `examples/demo/screens/contacts.json`
  (+ `contact-new-{pl,fr,nl}.json`, `contact-detail.json`).

### Toolbar and bottom bar: native app chrome (T-086, [ADR 0061](decisions/0061-native-app-chrome-toolbar-and-bottom-navigation.md))

The app draws a native top app bar for each screen and, when the server has a
[navigation](#navigationjson), a bottom navigation bar. **Neither is in the RC document**: the screen
describes them, the server sends them in the `X-Composecast-Screen-Chrome` header, and the app draws
them with its own toolkit (`sdk-android`: `ScreenDocument.chrome`).

```json
{ "id": "contacts", "title": "Contacts",
  "toolbar": {
    "navigation": "auto",
    "actions": [ { "icon": "add", "label": "Add contact",
                   "action": { "type": "navigate", "screen": "contact-new-pl" } } ] },
  "bottomBar": true,
  "components": [] }
```
- The toolbar's title is the screen's `title`. `navigation`: `auto` (default: an arrow back when there
  is a screen to go back to), `close` (an X, same behavior), `none`.
- **The toolbar is optional per screen:** `"toolbar": {"hidden": true}` = this screen has no top app
  bar (a home screen with its own header, a full-screen page); the screen then starts under the
  status bar. Without `toolbar` the screen gets the default bar: its title and the back arrow.
- The generic apps (`app-shell`: no-code apps and the Preview app) draw only what the server asks
  for: the toolbar is 100% controlled by the admin panel (ADR 0064). The Preview app's own controls
  (`Refresh`, `Create with AI`, `Settings`) live in an always-visible sticky notification instead.
- `actions`: at most 3 icon buttons. `icon` is a name from the catalog below, `label` its
  accessibility text (≤ 40 characters), `action` any action that works outside the document:
  `navigate`, `open_url`, `reload`, `track`, `custom`, `event` (without `value`). `toggle`/`show`/`hide`
  are refused. Strings may bind `{{params.*}}` and data sources, not `host`/`values`/`inputs`.
- `bottomBar: false` hides the bottom navigation bar on this screen (details, forms); unset = shown.
- Icon catalog (`ChromeIcons.NAMES`): `account_box`, `account_circle`, `add`, `add_circle`,
  `arrow_back`, `arrow_forward`, `build`, `call`, `check`, `check_circle`, `close`, `date_range`,
  `delete`, `done`, `edit`, `email`, `exit_to_app`, `face`, `favorite`, `favorite_border`, `home`,
  `info`, `list`, `location_on`, `lock`, `mail_outline`, `menu`, `more_vert`, `notifications`,
  `person`, `phone`, `place`, `play_arrow`, `refresh`, `search`, `send`, `settings`, `share`,
  `shopping_cart`, `star`, `thumb_up`, `warning`.
- Cases: `ChromeTest`.

### Data sources and bindings (T-006)

A screen may declare `params` (`{"lat": {"default": "52.52"}}`; no default = required → 400),
`data` (name → `{url, headers, timeoutMs=5000, cacheSeconds=60, optional=false}`, GET + JSON only),
`lookups` (name → value table, `"*"` = fallback), `plurals` (name → word forms, T-103) and `error` (components shown when a non-optional
source fails; without them the server answers 502). String fields (`title`, `text.text`,
`image.url/alt`, `button.label`, action strings incl. `modifier.action`) may contain `{{path | filter:arg}}`:
- roots: `params`, a source name, a repeat `as` name, `$index`; steps `.key`, `[n]`;
- filters: `round[:digits]`, `date:'EEE'`, `lookup:table`, `default:'text'`, `plural:name`, `upper`, `lower`,
  `append:'text'`, `plain` (HTML from an API → text: tags removed, `<p>`/`<br>` → line breaks, entities decoded);
- a filter argument that is unquoted and has `.` or `[` is a **path** in the same scope (T-041),
  allowed in `append` and `default`: `{{h.code | append:'-' | append:h.is_day | lookup:icon}}` picks
  `"0-1": "☀️"` / `"0-0": "🌙"` (a lookup by two values); a missing path appends `""`;
- missing value → empty string; integral numbers print without `.0`;
- `{{secret.NAME}}` = env `COMPOSECAST_SECRET_NAME`, **only** in `data.*.url`/`headers`;
  scheme + host of a source URL must be literal; substituted values are URL-encoded.

`{"type": "repeat", "items": "shows" | {"day": "meteo.daily.time", "max": "…"}, "as": "d",
"limit": 7, "template": […], "empty": […]}` — an object of paths zips parallel arrays by index.
Everything is checked at load (unknown root/filter/lookup, misplaced secret) with the JSON path.
Full example: `examples/demo/screens/data.json`; cases: `BindingTest`, `DataBindingTest`.

## Custom components (T-049, [ADR 0033](decisions/0033-custom-components-raw-rc-json.md))

A definition has either a hand-written RC JSON `body` or a **`design`** drawn in the admin's
component designer (T-057, [ADR 0034](decisions/0034-component-designer.md)), from which the body
is compiled on every read (designed components are stored without `body`):

```json
{ "id": "promo-card", "rcVersion": "1.0.0-alpha23", "params": { "title": {} },
  "design": { "width": 360, "height": 160, "cornerRadius": 20, "elements": [
    { "id": "bg", "type": "rect", "w": 360, "h": 160, "anchor": "stretch", "fill": "#FF3B5BDB", "fill2": "#FF7048E8", "gradientAngle": 0 },
    { "id": "icon", "type": "path", "x": 290, "y": 28, "w": 48, "h": 48, "anchor": "right", "stroke": "#FFFFFFFF", "strokeWidth": 3,
      "path": "M8 16 L24 8 L40 16 L40 36 L24 44 L8 36 Z", "pathWidth": 48, "pathHeight": 48 },
    { "id": "title", "type": "text", "x": 20, "y": 22, "w": 250, "h": 30, "text": "{{params.title}}", "fill": "#FFFFFFFF", "fontSize": 22, "bold": true },
    { "id": "go", "type": "tap", "x": 20, "y": 108, "w": 120, "h": 36, "action": "navigate:data" } ] } }
```

- Units are dp on an artboard `width` wide (default 360, the **design width**); the component is
  `height` high. `widthMode`: `fill` (default) fills the place the screen gives it (screen width,
  grid cell) and elements follow their `anchor`; `wrap` makes it exactly `width` dp wide (badges,
  bubbles, buttons). Elements are listed bottom first.
- Types: `rect` (`radius`), `ellipse`, `line` (from x,y to x+w,y+h; w/h may be negative), `path`
  (SVG data in the element's box, or in `pathWidth`×`pathHeight` scaled to w×h), `text` (`text`,
  `fontSize`, `bold`, `textAlign` start/center/end, `maxLines`; `fill` is its color), `tap` (an
  invisible area with `action`).
- Paint: `fill` (`#AARRGGBB`, `{{params.x}}`, `{{brand.x}}`), `fill2` + `gradientAngle` (linear
  gradient, 0 = left to right), `stroke` + `strokeWidth`, `opacity` 0..1, `rotation` (degrees,
  shapes). Any element may have an `action` (tap area on top). `hidden: true` keeps it unrendered.
- `anchor` on other widths: `left` (default), `right`, `center`, `stretch` (grows with the
  component). Texts and tap areas cannot start above the top or outside the sides.

A screen uses a custom component by id; `args` are strings (bindable like any text):

```json
{ "type": "custom", "component": "parcel-tile",
  "args": { "title": "{{parcels.count}} w drodze", "icon": "M4 12 L30 12 L30 34 L4 34 Z", "action": "navigate:parcels" },
  "modifier": { "padding": 8 } }
```

The definition lives in `<data dir>/components/<id>.json` (files mode) or in the admin panel
(**Components**). Its `body` is **raw Remote Compose JSON** (`RemoteComposeJsonParser` format), not
our model:

```json
{ "id": "parcel-tile", "title": "Parcel tile", "rcVersion": "1.0.0-alpha23",
  "params": { "title": {}, "icon": { "default": "M8 8 L40 8 L40 40 L8 40 Z" },
              "action": { "type": "action" }, "accent": { "type": "color", "default": "#FFCD00" },
              "height": { "type": "number", "default": "150" } },
  "body": { "type": "box", "modifiers": [ { "fillMaxWidth": 1 }, { "height": "{{params.height}}" }, { "clip": 16 },
                                          { "onClick": { "type": "hostAction", "name": "{{params.action}}" } } ],
            "children": [ { "type": "canvas", "modifiers": [ { "fillMaxSize": 1 } ], "commands": [ … ] },
                          { "type": "text", "text": "{{params.title}}", "color": "#FFFFFF" } ] } }
```
- Definition fields: `id`, `title`, `description`, `version` (≥ 1), `rcVersion` (the RC release the
  body was validated with), `minApiLevel` (default 8: older clients get nothing in its place),
  `params` (name → `{type: text|color|number|action, default, description}`; no default =
  required), `body`. Full example: `examples/demo/components/parcel-tile.json`.
- In the body: `{{params.<name>}}` (a string that is exactly a `number` placeholder becomes a JSON
  number) and `{{brand.<field>}}` (`primaryColor`, `secondaryColor`, `backgroundColor`,
  `surfaceColor`, `textColor`, `outlineColor`, with the renderer's defaults). An `action` arg is the
  wire form (`navigate:detail?id=1`, `open_url:…`) and goes into `hostAction.name`.
- A `color` arg is `#RRGGBB`, `#AARRGGBB`, a binding, or a brand color: `"accent": "{{brand.primaryColor}}"` follows the
  brand and light/dark mode like `{{brand.<field>}}` in the body (T-081). Other param types refuse a brand color, and a
  param's `default` must be hex. A data source named `brand` cannot fill an arg with a field of one of those six names.
- **Allowed** (whitelist, checked with the path): components `box row column text canvas spacer flow
  fitBox collapsibleRow collapsibleColumn`; canvas commands `paint setColor setStyle setStrokeWidth
  draw{Rect,Line,Path,Circle,Oval,RoundRect,Arc,Sector,TextAnchored,TextOnPath,TextOnCircle,TweenPath}
  save restore scale rotate translate skew clipRect clipPath`; paint ops without runtime shaders
  (`shader: 0` resets a gradient); every modifier except `include*`; actions only `hostAction` with
  a `name` our app decodes. Body ≤ 64 KB, ≤ 1000 components + commands, depth ≤ 32.
- RC JSON rules that differ from our model ([remote-compose.md → RC JSON](remote-compose.md#rc-json-remotecomposejsonparser--spike-for-custom-components-verified-alpha23-2026-11-26)):
  **modifier order is Compose order** (`padding` before `background` = outside it); a `canvas`
  takes only `commands` (`children` are an error: put the canvas and the components in a `box`);
  **canvas units are pixels** (`width`, `height`, `density` are expressions: `"width - 64 * density"`,
  `{ "type": "scale", "sx": "density", "sy": "density" }` inside `save`/`restore` draws in dp);
  path data knows only **absolute `M L H C S Q A Z`** (plus `a`), no `V` and no relative commands.
- Checked when loaded/saved: the definition, the whitelist before and after substituting sample
  args (defaults, else `Text`, `#FF808080`, `1`, `reload:`), and a trial parse; every `custom` in a
  screen must name a known component and pass fitting args. At render a bound arg that breaks the
  body (e.g. data text used as path data) leaves the component out with a warning, never the screen.
  Cases: `CustomComponentsTest`.

## brand.json

`<data dir>/brand.json` (optional) = `BrandConfig`, served by `GET /brand` and used by the renderer:

```json
{"name": "Weather", "primaryColor": "#1565C0", "secondaryColor": "#90CAF9",
 "backgroundColor": "#F4F8FC", "surfaceColor": "#FFFFFF", "textColor": "#0D2A4A", "outlineColor": "#BBDEFB"}
```

Colors are `#RRGGBB` or `#AARRGGBB`. `primaryColor`: buttons, expandable `+`/`−`; `backgroundColor`:
the screen (default `#FFFFFF`); optional (T-040) `surfaceColor`: card and expandable background
(default `#F3EDF7`), `textColor`: text without `color` (default `#1C1B1F`), `outlineColor`: divider
without `color` (default `#D0C8DC`). A component's own `color` / `modifier.background` wins.

## navigation.json

`<data dir>/navigation.json` (optional; admin mode: **Admin → Navigation**, MCP `set_navigation`) =
`NavigationConfig`, the app's bottom navigation bar, served by `GET /navigation` (T-086, ADR 0061):

```json
{ "items": [
  { "id": "contacts", "label": "Contacts", "icon": "person", "screen": "contacts" },
  { "id": "about", "label": "About", "icon": "info", "screen": "about", "params": { "from": "tab" } }
] }
```

No items (or `{}`) = no bar; otherwise 2 to 5. `id`: letters, digits, `_`, `-`, unique; `label`: ≤ 40
characters; `icon`: from the catalog above; `screen`: a screen of this server (checked when the
screens are built, so such a screen cannot be removed); `params`: fixed query parameters. The first
item is where the app starts; each tab keeps its own back stack (`ComposeCastTabs`).
The demo's copy: [`examples/demo/navigation.json`](../examples/demo/navigation.json) (Home, Dashboard,
Charts, Controls; `demoNavigation` in the DSL, kept equal by `JsonScreensTest`).

