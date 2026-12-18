# 0054 — On-device dynamic values (`{{device.*}}`, themed colors, `showIf`)

- Status: Accepted
- Date: 2026-12-18

## Context

T-020 adds values evaluated locally by the Remote Compose player with no server round-trip: live
clock/date text, countdowns, formatted numbers, per-field light/dark colors, and responsive
conditional visibility.

Two constraints shaped the design:
1. Server-side bindings (T-006, ADR 0008), reactive screen values (`values.*`), and host variables
   (`host.*`, ADR 0042) already share the `{{…}}` template syntax. On-device values must never
   collide with server data sources.
2. Verified in RC 1.0.0-alpha25 sources (`remote-core`):
   - `TimeAttribute` and `ConditionalOperations` extend `PaintOperation` and do **not** implement
     `ComponentData`, so `LayoutComponent.inflate()` silently drops them inside `Column`/`Row`/`Box`.
   - `TimeAttribute.paint()` runs in the paint loop *after* `CoreDocument.paint()` already laid out
     the tree and called `updateOps()`, causing frame-1 text clipping (measured at `0d 00:00:00`)
     and missed frame-1 `wakeIn` repaints without an `ID_TIME_IN_SEC` listener.
   - `ID_EPOCH_SECOND` (`Rc.Time.INT_EPOCH_SECOND`) is updated by `TimeVariables.updateTime()`
     *before* layout, and `IntegerExpression` is `VariableSupport` + `ComponentData` (exact 32-bit
     integer seconds until 2038, avoiding float32's ~194-day 1-second precision limit).
   - `RemoteComposeState.updateFloat(id, value)` mirrors `(int) value` into `mIntegerMap[id]` and
     notifies listeners, so a `FloatExpression` (`ifElse`) in `global { }` drives
     `ComponentVisibilityOperation` in `DATA` mode and before every layout pass (frame 1 + resize).
   - `ID_API_LEVEL` is `CoreDocument.DOCUMENT_API_LEVEL + BUILD` (`8.0f` on alpha25), **not**
     Android's `Build.VERSION.SDK_INT`.

## Decision

1. **Reserved `device` root (`Roots.DEVICE`)**: `{{device.now}}`, `{{device.now | date:'…'}}`,
   `{{device.now | countdown:'<ISO-8601>'[:'<format>']}}`, `{{device.windowWidth}}`,
   `{{device.windowHeight}}`, and `{{device.apiLevel}}` reuse the `{{…}}` template syntax. `Binder`
   preserves `{{device.*}}` alongside `{{values.*}}` and `{{host.*}}`; `sdk-server` compiles them
   into RC expressions (`DeviceValues.kt`).
2. **`number` filter**: `{{x | number[:decimals[:'us'|'eu'|'space']]}}` formats numbers with 3-digit
   grouping and fixed decimals on both server-bound values (`Binder`) and on-device floats
   (`TextFromFloat` with `Grouping.By3`, `PadAfter.Zero`, `Options.Rounding`).
3. **Countdown**: targets within 32-bit Unix epoch seconds (until 2038) compile to `IntegerExpression`
   in `global { }` over `Rc.Time.INT_EPOCH_SECOND` plus a dummy `seconds() * 0f` listener for
   1-second repaints; later targets fall back to `TimeAttribute` (`TIME_FROM_NOW_SEC`) in `global { }`.
4. **Per-field light/dark colors (`ThemedColor`)**: every screen color field accepts
   `{ "light": "#RRGGBB", "dark": "#RRGGBB" }` in JSON (and `ThemedColor.of(light, dark)` →
   `{{themed:…|…}}` in Kotlin). `ColorSerializer` keeps a `PrimitiveKind.STRING` descriptor so the
   admin visual editor (`FormSchema`) continues to render color pickers. The renderer deduplicates
   each pair into one `ColorTheme` op emitted inside `Global` (`writer.addThemedColor`).
5. **Conditional visibility (`modifier.showIf`)**: `ShowIf(windowWidthAtLeast, windowWidthBelow,
   windowHeightAtLeast, windowHeightBelow, apiLevelAtLeast)` compiles to `FloatExpression` `ifElse`
   products in `global { }` wrapped in `RcInteger` (`rcIntegerOf`), driving `Modifier.visibility`
   (combined with `modifier.visibility` when both are set, including spacing spacers).

## Consequences

- Data sources cannot be named `device` (reserved root, validated at build time).
- Cached static/bound documents keep live clocks, countdowns, light/dark colors, and responsive
  sections current on the device with zero network requests.
- `sdk-android`'s `ScreenDocument.fromBytes` accepts an optional `java.time.Clock` so Roborazzi
  screenshots and tests of time-dependent screens stay deterministic across machines and timezones.

## How to verify it still holds

- `./gradlew :protocol:test :sdk-server:test` (`DeviceValuesTest`, `DeviceValuesRenderTest`).
- `./gradlew :compat-tests:verifyRoborazziDebug` (`DynamicValuesTest`, `dynamic.png`,
  `dynamic-dark.png`, `dynamic-tablet.png`).
- Emulator check on `dynamic` screen: clock + countdown tick with zero HTTP requests;
  `adb shell cmd uimode night yes` switches custom themed colors live.
