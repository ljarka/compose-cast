# protocol — AGENTS.md

Shared types and constants used by server, admin and Android client, including the **screen
model** (`ScreenDefinition`), the source format of every screen — DSL, JSON files, admin panel
([ADR 0015](../docs/decisions/0015-screen-model-is-the-product.md)). The model is **not** a wire
format: apps receive Remote Compose documents rendered from it by `sdk-server`.

## Scope

This module only. **Do not** import `sdk-server`, `server-app`, or `sdk-android` from here.

## Key files

| File | Purpose |
|---|---|
| `Layout.kt` | `Modifier` (box model, ADR 0020, incl. `gradient`, `scroll`, `semantics`, `visibility`, `showIf`), `ShowIf` (T-020), `Padding` (number or sides), `Dimension` (dp / `fill` / `wrap`), `Border`, `Gradient` (`GradientKind`), `Shape`, `Alignment`, `Arrangement`, `ScrollDirection`, `Semantics`, `SemanticsRole`, `Visibility`, `VisibilityTransition` + their JSON serializers |
| `Screen.kt` | `ScreenDefinition` (+ `params`, `data`, `live` (`Live(everyMs)`, T-047), `lookups`, `values` (`ScreenValue`), `host` (`HostVariable`, `HostType`, T-068), `error`; `problems()`/`contentProblems()`/`warnings()`/`validate()`), `ScreenJson` (`encode`, `decode` throws, `check` returns `Checked(screen, problems)` for the admin editor) |
| `ScreenValidation.kt` | All screen validation (structure, modifiers, colors, actions, bindings, source URLs, screen values & sliders), called by the `ScreenDefinition` members |
| `CustomComponent.kt` | T-049 ([ADR 0033](../docs/decisions/0033-custom-components-raw-rc-json.md)): `ComponentDefinition` (id, version, `rcVersion`, `minApiLevel`, `params`, raw RC JSON `body`; `problems()` = own fields + undeclared `{{params.x}}`/unknown `{{brand.x}}`, `argProblems(args, at, bound)`, `resolveArgs`, placeholder helpers), `ComponentParam` + `ComponentParamType` (text/color/number/action, `problem(value)`), `ComponentJson` (`encode`/`decode`/`check`). The RC grammar itself is checked in `sdk-server` |
| `ComponentDesign.kt` | T-057 ([ADR 0034](../docs/decisions/0034-component-designer.md)): `ComponentDesign` (design `width`, `height`, `widthMode` `fill` (default: `fillMaxWidth`) / `wrap` (RC JSON `width` = design width), `cornerRadius`, `elements` bottom first), `DesignElement` (rect/ellipse/line/path/text/tap, x/y/w/h dp, `DesignAnchor`, fill/fill2 gradient, stroke, opacity, rotation, path + `pathWidth/Height`, text fields, `action`, `hidden`), `problems()` (paths `design.elements[i].…`), `toBody()` → RC JSON: shapes in shared canvases (`save` → `translate` by anchor expression in px → `scale(density)` → own dp box), texts and tap areas placed with **padding, never `offset`** (RC JSON 14–15); tap areas get `{"ripple": true}` before `onClick` (touch-down feedback, remote-compose.md behavior 27). `ComponentJson.check` compiles `design` into `body`; `encode` drops the body of designed components |
| `Component.kt` | `Component` (Text, Image, Icon, Model3d (T-105), Divider, Card, Button, Spacer, Repeat, Expandable, Tabs (`TabItem`), Column, Row, ButtonGroup (2..5 buttons), Box, FitBox, Flow, Grid, Carousel (T-106), Include (T-109, ADR 0074); dashboard: Gauge, Sparkline, Kpi — T-047; charts: Progress, Chart, Rating — T-018; stateful controls: Switch, Checkbox, RadioGroup, Segmented — T-017; interactive: Slider, Stepper; Gauge/Progress `segments`; `Custom` — T-049), `strings()`/`childLists()`/`hasBindings()`, `Action.strings()`, `NumberList` (numbers in a bound string: gauge value, sparkline/chart values), `NumberListStringSerializer` (decodes `Chart.values`/`Sparkline.values` from either a string or a JSON array of numbers, encodes as string), `NumberStringSerializer` (a number or a string, for `Model3d.rotation` and the `value` of `Gauge`, `Progress`, `Rating`, `Kpi`, `DonutSegment`; T-081) |
| `ComponentOptions.kt` | `TextStyle`, `FontWeight`, `TextAlign`, `TextOverflow`, `ContentScale`, `ButtonVariant`, `ChartKind` |
| `Binding.kt` | Data sources (T-006, [ADR 0008](../docs/decisions/0008-server-side-data-sources.md)): `ParamSpec`, `DataSource`, `RepeatItems` (path or zipped parallel arrays), `Template` parser for `{{path \| filter:arg}}` (unquoted `a.b` args are paths, `FilterCall.paths`, T-041), `Filters` (names/arity incl. `countdown` and `number` + `NUMBER_STYLES`, `PATH_ARGUMENTS`), allowed roots (`Roots.DEVICE` reserved for T-020) |
| `DeviceValues.kt` | T-020 ([ADR 0054](../docs/decisions/0054-device-dynamic-values.md)): `DeviceValues` (`now`, `windowWidth`, `windowHeight`, `apiLevel`), `parseDatePattern` (`DateField`), `parseCountdownFormat` (`CountdownField`), `countdownTarget` (ISO-8601 → epoch ms), and validation |
| `Plurals.kt` | T-103 ([ADR 0075](../docs/decisions/0075-plural-forms-picked-on-the-device.md)): CLDR plural rules as data (`Rule`, `Form`, `Test`), `rule(language)`, `indexOf(number)`; `PluralForms` = a word in a screen's `plurals`, used by the `plural` filter on server and device values |
| `Gestures.kt` | T-019 ([ADR 0055](../docs/decisions/0055-gestures-haptics-and-effects.md)): `Offset` (dp pair of `translate`/`offset`), `Haptic` (wire names; the `RcHaptic` mapping lives in the renderer), `HapticCodec` (`haptic:<kind>` host action, not an `Action`), `Modifier.hasGestureAction`, `effectProblems` (alpha `[0,1]`, scale `> 0`, finite rotation/zIndex, shifts within ±10000 dp). `Modifier` fields: `longPressAction`, `doubleTapAction`, `haptic`, `ripple`, `alpha`, `rotation`, `scale`, `translate`, `offset`, `zIndex` |
| `TextInput.kt`, `RcVersion.kt` | T-021 ([ADR 0056](../docs/decisions/0056-text-input-and-rc-version-gate.md)): `KeyboardType`, `ImeAction`, `InputFilter`, `Capitalization`, `InputNames` (`input:<name>`), `Component.TextField` (`textField`), `Roots.INPUTS` (`{{inputs.<name>}}`), `RcVersion` parser/comparator, `ScreenDefinition.requiredRcVersion()` (`ALPHA_25` for `TextField` and `Model3d`) |
| `ThemedColor.kt` | T-020 ([ADR 0054](../docs/decisions/0054-device-dynamic-values.md)): `ThemedColor` (`of(light, dark)` → `{{themed:#…\|#…}}`, `parse`, `isThemed`) + `ColorSerializer` (accepts string or `{ "light", "dark" }`, writes `{ "light", "dark" }`, `PrimitiveKind.STRING` descriptor for admin forms) |
| `Reactions.kt` | T-108 ([ADR 0073](../docs/decisions/0073-sounds-and-particles-answer-a-gesture.md)): `Sound`, `Particles`, `MotionNames` (variables the app sets in a document) |
| `Tilt.kt` | T-107 ([ADR 0072](../docs/decisions/0072-tilt-follows-the-phone.md)): `Tilt` (`shift`, `turn`), its limits, `nestedLayerProblems` (the player draws one graphics layer at a time) |
| `CarouselValidation.kt` | T-106: page width, spacing, and pages the device could hide (ADR 0071) |
| `HostLists.kt` | T-085 ([ADR 0057](../docs/decisions/0057-host-lists-for-on-device-data.md)): host lists (`HostType.List`, `HostVariable.fields`/`size`): `MAX_SIZE` (200), cell/count names (`<list>_<i>_<field>`, `<list>__count`), `expand()` (lists → scalar host variables, used by validation, renderer and SDK), `listOf(repeat items, host)`. Validation (`ScreenValidation.kt`): list declarations, clashes, `repeat` over `host.<list>` (declared fields, no filters, no list fields in actions, no `limit`), `showIf.host` (`hostAtLeast`/`hostBelow`) on a float. `Component.withModifier` (moved from the renderer, used by the Binder) |
| `Action.kt` | `Action` (Navigate, OpenUrl, Reload, Track, Custom, Event (T-068); on-device: Toggle, Show, Hide) + `ActionCodec` (wire form) |
| `Actions.kt` | `Actions` (wire type names, used only by the codec), `Headers` (HTTP headers, incl. `LIVE` = `X-Composecast-Live`), `PreviewIds` (`__preview-` prefix shared by server and app, ADR 0027/0030) |
| `Chrome.kt` | Native app chrome (T-086, [ADR 0061](../docs/decisions/0061-native-app-chrome-toolbar-and-bottom-navigation.md)): `Toolbar`/`ToolbarAction`/`ToolbarNavigation` (`ScreenDefinition.toolbar`, `bottomBar`, `chrome`), `ScreenChrome` (header `Headers.SCREEN_CHROME`), `NavigationConfig`/`NavigationItem` (`GET /navigation`, `problems()`), `ChromeIcons` catalog, `ChromeJson` (strict authoring, lenient wire) |
| `BrandConfig.kt` | Brand colors + font, served as JSON by `GET /brand`; `problems()` (field-named, same color rule as screens; admin settings) |
| `PublicApp.kt` | Public app summary (`slug`, `name`, `default`, `url`) returned by `GET /apps` (T-090, ADR 0062) |

## Actions wire format

Inside a Remote Compose document an action is the host-action name (a string, max 4000 chars):
`navigate:<enc screen>[?<enc k>=<enc v>&…]`, `open_url:<url raw>`, `reload:`,
`track:<enc event>[?params]`, `custom:<payload raw>`, `event:<enc name>[?args]`; `enc` = URL encoding (UTF-8). Params keep
insertion order. `ActionCodec.decode` returns `null` for unknown/malformed input (old apps ignore
newer actions); there is no "unknown" `Action`, so JSON definitions stay strict.
Details and test cases: `ActionCodecTest`. `haptic:<kind>` (T-019, `HapticCodec`) is a separate host
action the SDK performs and never decodes as an `Action` (ADR 0055); `GesturesTest`.

## Screen JSON format

One screen per file, `<id>.json`; discriminator `"type"`; defaults omitted; strict (unknown keys
fail with the source and the JSON path). Every component, modifier, binding and filter:
**[docs/screen-json-format.md](../docs/screen-json-format.md)** — update it with every model change.
Full examples: `examples/demo/screens/`; cases: `ScreenJsonTest`, `LayoutTest`, `BindingTest`.

## Rules

- **Explicit API (T-055):** `kotlin { explicitApi() }` — every non-private declaration states
  `public` or `internal`. New helpers default to `internal`; `public` is a published-API decision.
- **No RC types here** — `protocol` must stay pure Kotlin + kotlinx.serialization. No Remote
  Compose imports ever ([ADR 0002](../docs/decisions/0002-confine-restricted-remote-compose-api.md),
  rule R3 in `scripts/check-architecture.sh`).
- Only what server **and** app must agree on goes here (plus the screen model, ADR 0015); no
  speculative placeholders — unused `BrandTokens`, `Variables`, `Headers.BRAND_ETAG` were removed
  (2026-11-07). New shared constants (action types, header names) go here, not in
  `sdk-server` or `sdk-android`.
- Adding a field to `BrandConfig` is a protocol change — update both the server
  DSL and the Android client. New fields are optional with a default (the app decodes with
  `ignoreUnknownKeys`; null fields are not encoded): `surfaceColor`, `textColor`, `outlineColor`
  (T-040) are only used by the renderer, so the app needed no change. `server-app` decodes
  `brand.json` strictly: a file with new fields needs a server at least that version.

## Dependencies

None (pure Kotlin + kotlinx.serialization).

## Test

```bash
./gradlew :protocol:test   # ActionCodecTest, ScreenJsonTest
```

## Publishing (T-024)

Published as `io.composecast:protocol:<version>` (`maven-publish`; repository setup in the root
`build.gradle.kts`: dry run into `build/maven-dry-run`, Reposilite in the release workflow). Its
public API is used by published apps: a breaking change needs a new compose-cast version.
