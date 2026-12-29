# sdk-server — AGENTS.md

Kotlin DSL facade that renders server-driven screens to **Remote Compose binary documents**.

## Scope

This module only. Load `protocol/AGENTS.md` for shared types.
Do NOT load `server-app`, `sdk-android`, or other modules unless cross-cutting.

## Key Files

| File | Purpose |
|---|---|
| `ScreenDsl.kt` | `ScreenBuilder` (`hostList` — T-085, `text`, `image`, `icon`, `model3d`, `divider`, `card`, `button`, `spacer`, `expandable`, `tabs`, `switch`, `checkbox`, `radioGroup`, `segmented`, `column`, `row`, `box`, `fitBox`, `flow`, `grid`, `carousel`, `include`, `gallery`, `repeat`, `gauge`, `progress`, `chart`, `rating`, `sparkline`, `kpi`, `slider`, `stepper`, `buttonGroup`, `custom`, `value`, `host`, `param`, `data`, `lookup`, `error`) → `ScreenDefinition` |
| `DataLoader.kt` | `DataLoader` fun interface (`DataRequest` → body), `HttpDataLoader` (http/https, ≤ 2 MB, redirects), `DataSourceException` (→ 502) |
| `Binder.kt`, `Includes.kt` | T-109 (ADR 0074): `Includes` checks `include` components (depth ≤ 8, expansions ≤ 128, expanded nodes ≤ 2000, memoized graph walk) and puts the included screens in their place, static ones once at build, others at the end of every `BoundScreen.bind`. T-006 execution: `DataFetcher` (bounded parallel fetch/include pools with caller-runs fallback, secrets from env), `DataCache` (LRU 256 per URL + headers, TTL `cacheSeconds`, failures 10 s), `BoundScreen` (lazy `requiredRcVersion`, params → fetch → model-to-model bind → `validate()`, preserving `{{values.*}}`, `{{host.*}}` and `{{device.*}}`), host-list repeats (T-085, ADR 0057: `bindHostRepeat` = `size` rows whose `{{alias.field}}` become `{{host.<list>_<i>_<field>}}` via an internal marker item, each row `showIf.host` count > i, `empty` count < 1), filter implementations (path arguments resolved in the expression's scope, T-041; `plain`: HTML → text, T-031; `number`: grouped decimals, T-020), secret masking in logs |
| `CustomComponents.kt` | T-049 ([ADR 0033](../docs/decisions/0033-custom-components-raw-rc-json.md)), no RC types: `RC_VERSION` (from `rc-version.properties`, filled from `libs.versions.toml` by `processResources`), `check(definition, brand)` (definition + whitelist + trial parse; the admin editor), `sampleArgs`/`requiredSampleArgs`, `uses(screen)` |
| `ScreenRegistry.kt` | `composeCast {}` builder (`screen {}`, `dynamicScreen {}`, `screen(definition)`, `screensFrom(dir)`, `component(definition)`, `componentsFrom(dir)` (optional dir), `brand`, `navigation` (T-086: items must open registry screens; `ScreenRegistry.navigation`); at build: components checked — same `rcVersion` must pass, another release that fails = **broken** (warned, skipped), every `custom` use checked against its definition), `ScreenRegistry.components()`/`brokenComponents()`, `ScreenRegistry` (`render(id, RenderContext)`), `RenderContext`, `ScreenParameterException`, `RemoteScreen` (definition, bytes, `chrome`, `etag` incl. chrome, `structure`), `ScreenRegistry.dataUpdate(screen, context)` (same bound definition re-encoded with `DOC_DATA_UPDATE`, no data fetched again) |
| `LiveFrames.kt` | T-047 (ADR 0029): `LiveFrames(id, context, registry)` → `next()`: first full, then null (same bytes) / data update (same `structure`) / full (structure changed); `everyMs`; `document` = the last full document (T-056: a late viewer of a shared feed starts from it). `Documents.describe/structure` for tests and tools without RC types |
| `ImageCache.kt` | Thread-safe LRU (256) of fetched images; failures cached 60 s only |
| `BrandTheme.kt` | Effective light/dark brand color maps (`BrandTheme.of(brand)`) with the renderer's built-in defaults, without exposing RC types |
| `render/` | **Only** package using the Remote Compose creation API (rule R1), all `internal`: `RemoteComposeRenderer.kt` (entry: `render(…, dataUpdate)`, `structure(bytes)` = hash of the operations with replaceable values reduced to type + id, profiles/API levels, image fetch + `PlatformServices`, `describe`, `parseColor`; `RenderEnv`, `EncodedImage`), `Nodes.kt` (`renderChildren`, `renderNode` dispatch, text), `Containers.kt` (card, column, row, box, fitBox, flow, grid; plain row/column `spacing` = RC `spacedBy` when no weights and start/center/end, else spacers — remote-compose.md behavior 21), `Images.kt` (image, icon; `imageAlpha` 0.999 so RC resets the paint, remote-compose.md behavior 22; `prepareDocumentImages` caps combined RGBA bitmap memory at 18 MB, behavior 28; `ClientImageRefs` emits `USER:image:` placeholders for `ImageMode.ClientNamed` or 1×1 URL bitmaps for `ImageMode.ClientUrl`, ADR 0049), `Interactive.kt` (button, expandable; `variant: expressive` draws a pill behind the content with `canvasOperations` whose radius animates to 8 dp while pressed — `onTouchDown`/`Up`/`Cancel` set a named float, no ripple: `applyAction(…, ripple = false)`), `Stateful.kt` (T-017: `tabs`, `switch`, `checkbox`, `radioGroup`, `segmented` via `StateLayout` + optional `screen.values` sync; labels/spacers carry unique shared-element ids, `sharedAcrossStates`, remote-compose.md behavior 32; the switch track is one canvas over the branches animated by a named float, thumb grows on press instead of a row ripple; checkbox and radio draw on canvases from `global { }` progress expressions; the tab indicator and segment pill slide on an animated index with label colors following it, behavior 33), `Dashboard.kt` (gauge, sparkline, kpi on `Canvas` — T-047: each data value its own constant/array so live data updates can replace it by id, ADR 0029; `segments` splits the ring, gap converted to degrees on the device), `Charts.kt` (T-018: `progress` bar, also in `segments`, `chart` bar/area with sampled labels, `rating` 5-point stars with half-star clip, `renderGradientCanvas` themed linear/radial gradient), `ButtonGroup.kt` (`buttonGroup`: widths = expressions of the row width + animated presses, behavior 35), `Stepper.kt` (`stepper`: click = `setValue(v, clamped v ± step)`, remote-compose.md behavior 34), `ScreenValues.kt` (on-device `values` via `reserveFloatVariable` (slider) or `remoteNamedFloat("value:<name>")` — never `remoteFloat`, behavior 34b, `TouchExpression` slider, `createTextFromFloat` + `textMerge` dynamic text for `values.*` and `host.*`), `HostStates.kt` (T-068: `screen.host` named `USER:` variables in `global { }` + `resolveEventValue` for `Action.Event`; T-085: host lists declared through `HostLists.expand`), `RcJsonComponents.kt` (T-049: whitelist + limits `bodyProblems`, `substitute` of `{{params.x}}`/`{{brand.x}}` in the JSON tree, `parseProblem` = trial parse on a scratch writer, `render` = box with our modifier around the body or nothing + warning; `CustomEntry`, `CustomContext`), `RcJsonBridge.kt` (declares package `androidx.compose.remote.creation.json` to call the package-private `parseComponent`; ADR 0033), `VisibilityStates.kt` (on-device `modifier.visibility` integer states via `remoteNamedInteger` + `(state + 1) % 2` toggle), `DeviceValues.kt` (T-020, ADR 0054: `deviceText` for clock/date, `INT_EPOCH_SECOND` `IntegerExpression` / `TimeAttribute` countdown in `Global`, `formatRcFloat` grouping for `number`/`round`, and `ShowIfStates` via `FloatExpression` `ifElse` in `Global`, incl. `showIf.host` on a host float — T-085), `Modifiers.kt` (`Axis`, `Slot`, `combinedVisibility`, `boxModel` — skips redundant `defaultWidth`/`defaultHeight` when `weight` owns the axis, `applyAction` = `ripple()` + `onClick` on every click — touch-down feedback, misplaced on alpha25: remote-compose.md behavior 27, semantics, visibility + `animationSpec`, `sp`, `written`), `Mappings.kt` (model enums → RC), `RcInternals.kt` (`rcColorOf`, `rcColorId`, `rcIntegerOf`, `recordingModifier`, `canvasOperations`: RC internals reached by name since alpha25), `Style.kt` (colors, sizes); `Haptics.kt` (T-019: `Haptic.rcHaptic()`, compile-time proof each kind exists); `Modifiers.kt` T-019: `applyGestures` (long press / double tap via `onLongClick`/`onDoubleClick`, one `ripple()` and one `reactions.prepare()` per component, `ripple: false` opt-out), `applyAction(gesture, feedback, prepare)` (`haptic:<kind>` host action before the action); `Effects.kt` `applyEffects` (outermost: `zIndex`, then `offset` modifier or one `graphicsLayer` with `translate`+`offset` folded in as pixels); `PluralTexts.kt` (T-103, [ADR 0075](../docs/decisions/0075-plural-forms-picked-on-the-device.md): `pluralText` = `Plurals.Rule` as float expressions + `TextLookup`); line widths through `strokePx` (dp → pixels, history 255) |
| `glb/`, `ModelFiles.kt` | T-105 ([ADR 0070](../docs/decisions/0070-3d-models-from-glb-files.md)), no RC types: `GlbReader.read(bytes)` → `GlbModel` (parts by material, centered, scaled to 1; default pose with node transforms and skins). `GlbFile` = the container, every offset checked (files are untrusted); `GlbMaterials`, `GlbTextures` = base color, textures ≤ 1024 px; `GlbParts` cuts triangles where a texture repeats (the player does not repeat) and counts the limits. `ModelFiles.isGlb/problem` = the check for uploads (MCP `add_media`) |
| `ImageLoader.kt` | `ImageLoader` fun interface + `HttpImageLoader(allowPrivateHosts = false)` (http/https only, images ≤ 5 MB, `.glb` models ≤ 20 MB, no private/loopback/link-local hosts, ≤ 3 redirects each checked — T-026); `isPrivateAddress()`; inject a fake one in tests |

The screen model itself (`ScreenDefinition`, `Component`, `TextStyle`, `ScreenJson`, validation)
is in `protocol/.../Screen.kt` ([ADR 0015](../docs/decisions/0015-screen-model-is-the-product.md)).

## Usage

```kotlin
val registry = composeCast {
    brand(name = "MyApp", primaryColor = "#6200EE", secondaryColor = "#03DAC6")
    screen("home") {
        title = "Home"
        text("Hello", style = "h1")          // h1 | h2 | h3 | body | caption
        image("https://example.com/a.png", alt = "Hero")
        expandable("More info", expanded = false) { text("Toggled locally on the device") }
        button("Go", Action.Navigate("detail", mapOf("id" to "42"))) // RC hostAction("navigate:detail?id=42")
        button("Docs", action = "open_url:https://example.com")     // wire form, validated at build
        row(spacing = 12, verticalAlignment = Alignment.Center) {     // T-012, ADR 0020
            column(modifier = Modifier(weight = 1f, padding = Padding(12), background = "#FFFFFF",
                cornerRadius = 16, border = Border(1, "#D0C8DC"), action = Action.Navigate("detail"))) {
                text("Card", style = "h3")
            }
            box(modifier = Modifier(width = Dimension.Dp(48), height = Dimension.Dp(48), shape = Shape.Circle))
            { text("CC", modifier = Modifier(width = Dimension.Wrap)) }
        }
    }
}

// Same model from JSON files, one <id>.json per screen (format: protocol/AGENTS.md):
composeCast { brand(myBrand); screensFrom(Path.of("data/screens")) }

// Rendered per request from query params (/screens/movie?id=42); ctx.param() missing → 400:
composeCast { dynamicScreen("movie") { ctx -> text("Movie ${ctx.param("id")}") } }

// Bound screen (T-006): params + HTTP data sources + {{bindings}}, rendered per request:
composeCast(dataLoader = HttpDataLoader) {   // inject a fake DataLoader in tests
    screen("weather") {
        param("lat", default = "52.52")
        data("meteo", url = "https://api.open-meteo.com/v1/forecast?latitude={{params.lat}}&current=temperature_2m", cacheSeconds = 600)
        text("{{meteo.current.temperature_2m | round}}°", style = "h1")
        repeat(zip = mapOf("day" to "meteo.daily.time"), alias = "d") {  // or repeat("path.to.array") text("{{d.day | date:'EEE'}}") }
        error { text("Weather unavailable"); button("Retry", Action.Reload) }
    }
}

registry.render("movie", RenderContext(mapOf("id" to "42"))) // static: cached doc; bound/dynamic: fresh render
registry.get("home")?.document  // ByteArray, pre-rendered static screens only
registry.get("home")?.definition // ScreenDefinition; ScreenJson.encode(it) exports DSL screens to JSON
registry.get("home")?.describe() // decoded operation tree, for debugging
```

Screens are rendered once in `composeCast {}` (after the brand is known). Invalid input fails at
build time: DSL parsing (unknown text style or wire-form action) in `ScreenBuilder`, content
(`ScreenDefinition.validate()`: negative spacer, action that cannot reach the app or > 4000 chars,
blank id) when the screen is added, duplicate id / bad color in the registry. JSON errors name the
file and the JSON path; a file must be named `<id>.json`.

## Decisions

- **Explicit API (T-055):** `kotlin { explicitApi() }` — every non-private declaration states
  `public` or `internal`. New helpers default to `internal`; `public` is a published-API decision.
- RC creation API is confined to the `render` package ([ADR 0002](../docs/decisions/0002-confine-restricted-remote-compose-api.md)).
- Buttons are a clickable `Box` with brand `primaryColor` background; click = `hostAction(action)`.
- Node renderers are `RcScope` extensions taking a `RenderEnv` (brand colors + image cache);
  card/expandable background, default text and divider colors come from the brand's `surfaceColor`,
  `textColor`, `outlineColor`, falling back to `Style.kt` (T-040; unset = byte-identical documents);
  each new component group goes in its own file (keep files < ~400 lines, T-039).
- Containers/modifiers (T-012, [ADR 0020](../docs/decisions/0020-component-tree-and-modifiers.md)):
  `renderChildren(env, list, Slot, spacing)` — the `Slot` carries the parent's axis (default width: fill
  in columns, wrap in rows) and a `weigh` lambda captured in the Row/Column scope (RC's `weight` is
  scope-only); `boxModel()` emits weight → width → height → clip → background → border → click →
  component styling → padding. `spacing` = spacers between children. `shape: circle` = rounded clip
  with `CIRCLE_RADIUS` (alpha23 drops `CircleShape`, docs/remote-compose.md #10).
- `Component.Expandable` (T-008) renders a `remoteInteger(0)` state and a `Box`-wrapped
  `StateLayout` with two branches (initial state at index 0, toggled state at index 1) whose headers
  call `setValue(state, nextState)` — expanding/collapsing happens entirely on the device.
- Images are fetched at render time and embedded, named `image:<url>`; failed fetch → alt text
  ([ADR 0003](../docs/decisions/0003-embed-images-server-side.md)).
- SSRF (T-026): `HttpImageLoader` resolves the host and rejects it if any address is private; redirects
  are followed by hand (`Redirect.NEVER`) so every hop is checked. `sdk-server` never reads env: the
  opt-out is a constructor flag set by `server-app`. DNS rebinding is an accepted residual risk (KDoc).
  Tests of redirects use the JDK `HttpServer` with an injected address filter (no Ktor dependency).
- Units: DP density header; sizes in dp; fonts via `sp()` expression; image height expression in
  dp wrapped in `written(...)` ([ADR 0004](../docs/decisions/0004-units-dp-and-sp.md) — re-check its
  table on every RC upgrade).
- Static screens (DSL `screen`, JSON) are rendered once in `composeCast {}` (validation = fail
  fast) and ignore params; `dynamicScreen` is built, validated and rendered on every `render`.
  Params are query parameters, ids stay single path segments (they name `<id>.json` files) — T-003.
- Data sources (T-006, [ADR 0008](../docs/decisions/0008-server-side-data-sources.md)): a screen with
  `params`, `data` or `{{ }}` is **bound** — validated (incl. secrets present in env, date patterns)
  at build, then per request fetched in parallel, bound model-to-model and rendered by the
  unchanged renderer. `render()` blocks on fetches: call it off request threads. A failing
  non-optional source → `error` components, else `DataSourceException`. Secret values are replaced
  by `***` in logs; they never enter a document (secrets only allowed in source URLs/headers).
- `RemoteScreen.etag` = SHA-256 of the bytes (first 16 bytes, hex): covers everything rendering
  read, so no cache key needs maintaining when `RenderContext` grows (Etap 12 targeting).
- Rendering is thread-safe: one `RemoteComposeRenderer` per registry; `createRcBuffer` per call;
  shared state only in `ImageCache` and `DataCache` (verified by a 50-thread test).

- **Gestures and effects (T-019, [ADR 0055](../docs/decisions/0055-gestures-haptics-and-effects.md),
  remote-compose.md behavior 37):** `performHaptic` cannot run in a click, so haptics are
  `haptic:<kind>` host actions; effects wrap the whole component; `offset` inside a `graphicsLayer`
  would be clipped, so with a layer the shift is the layer's pixel translation. Tests:
  `GesturesRenderTest`.
- **Text input & RC version gate (T-021, [ADR 0056](../docs/decisions/0056-text-input-and-rc-version-gate.md),
  remote-compose.md behavior 38):** `render/InputStates.kt` (`InputStates`, `renderTextField`) emits
  `TextInputLayout` (op 60) over named `input:<name>` strings in `global { }`; single-line fields with
  an explicit dp height wrap the bound text in a box-filling `Row(vertical = Center)` so hint and text
  center together (the player pins content to the box top; wrap/multi-line fields stay untouched);
  `ScreenRegistry.render`
  checks `RenderContext.playerVersion` against `ScreenDefinition.requiredRcVersion()` and throws
  `UnsupportedClientVersionException` (426) for alpha23 / legacy `"1.0"` players. Tests: `TextInputRenderTest`.
- **3D models (T-105, ADR 0070, remote-compose.md "3D scenes"):** `render/Model3d.kt` defines meshes **inside each
  canvas**, stops a drag with `NotchesEven` and uses no ambient light in a lit scene, because the web player ignores
  or refuses the alternatives. Tests: `glb/GlbReaderTest`, `Model3dRenderTest`.
- **Carousel (T-106, behavior 42):** `render/Carousel.kt`; no custom easing or intrinsic width (`/play` refuses them). **Effects (T-107, behavior 43):** `render/Effects.kt`, `TiltValues.kt`; one graphics layer at a time, a gradient gets a box of its own inside it. **Reactions (T-108, behavior 44):** `render/Reactions.kt` (sound, confetti: a gesture writes the time, an impulse on a canvas over the screen starts then), `Sounds.kt`.

## Dependencies

- `:protocol` (api) — screen model, `Action`, `BrandConfig`
- `remote-creation-core`, `remote-creation-jvm`, `remote-core` (implementation)

## Test

```bash
./gradlew :sdk-server:test
```
