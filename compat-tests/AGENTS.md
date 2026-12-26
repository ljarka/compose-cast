# compat-tests — AGENTS.md

End-to-end screenshot tests: the server renders demo screens to RC documents; the Android player
(Robolectric + native graphics) plays them; Roborazzi captures PNGs as golden files.

## Scope

This module only. Touches both `sdk-server` and `sdk-android` at test time — that is intentional; only here and in
`preview-renderer` (the admin's phone preview, same Robolectric setup) may the two share a classpath (rule R12).

## Key files

| File | Purpose |
|---|---|
| `ImageAfterCanvasTest.kt` | An image after a custom component whose last fill is transparent is still drawn (RC paint leak, remote-compose.md behavior 22): counts red pixels with the real player |
| `DemoScreensScreenshotTest.kt` | Renders `demoScreens()` with a fake `ImageLoader` (no network), captures PNGs |
| `src/test/screenshots/main.png` | Golden for the `main` screen (README image) |
| `src/test/screenshots/onboarding.png` | Golden for the `onboarding` screen (README image) |
| `src/test/screenshots/actions.png` | Golden for the `actions` screen: one button per action type (README image) |
| `src/test/screenshots/brand-colors.png` | Golden for a DSL screen with brand surface/text/outline colors (T-040) |
| `ComposeCastFlowTest.kt` | T-059: the SDK's `ComposeCastFlow` against a **real** server (`server-app` `module()` on Netty, random port) and the real `ComposeCastClient`: tap → navigate with params, `onAction` interception, system Back, live screen socket open/close/reopen, error slot + Retry. Pumps the paused main looper while waiting (network answers resume there) |
| `HostListTest.kt` | T-085: a `repeat` over a host list — cell variables in the document, `setList` before the first frame fills rows / hides the rest / shows `empty`, row tap carries `{{$index}}`; goldens `host-list.png`, `host-list-empty.png` (in-place updates: emulator only, remote-compose.md behavior 40) |
| `HostBridgeTest.kt` | T-068: `ComposeCastHostState` updates `{{host.*}}` in place without refetching, and `Action.Event` delivers the updated value to `onActionValue` |
| `GradientThemeTest.kt` | T-018: `Modifier.gradient` switches `{{brand.*}}` color stops live between light and dark theme |
| `StatefulControlsTest.kt` | T-017: toggling a `switch` updates its bound `screen.values` float on-device and delivers it in `Action.Event` on submit |
| `StepperTest.kt` | `stepper` moves its screen value by `step` on the device and stops at the range end (value read back through `Action.Event`) |
| `DynamicValuesTest.kt` | T-020: live clock & countdown update when a mutable `Clock` advances with no refetch, `ThemedColor` switches live light ↔ dark, `showIf` hides/shows across phone vs tablet widths, and `number` grouping renders on the player |
| `PluralsPlayerTest.kt` | T-103: the player picks the same plural form as the server for every rule, and again when a host value changes (compared with a picture of the plain text) |
| `src/test/screenshots/dynamic*.png` | Goldens for the demo `dynamic` screen: phone light (`dynamic.png`), phone dark (`dynamic-dark.png`), tablet light (`dynamic-tablet.png`) with a fixed UTC clock (T-020) |
| `GesturesTest.kt` | T-019: tap, long press and double tap dispatch distinct actions on one component through the real player (double tap = `tap` then `double`), long-press/double-tap-only components ignore a single tap, `haptic:` host actions never reach `onAction` |
| `src/test/screenshots/effects*.png` | Goldens for the demo `effects` screen (T-019), light and dark; painted twice like a device, as every screenshot is since RC alpha26 (behavior 39); `zIndex` and layer expressions lag one paint, remote-compose.md behavior 37) |
| `TextInputTest.kt` | T-021: tapping `TextField` mounts an `EditText` overlay, typing updates the named string, and tapping Submit commits and delivers `Action.Navigate` with `{{inputs.q}}` |
| `src/test/screenshots/search*.png` | Goldens for the demo `search` screen (T-021), light and dark |
| `Model3dTest.kt`, `GeneratedModel.kt` | T-105: a generated mug (no network) in the real player: whole in every box and at every angle, turned by a sideways drag and by a live data update, a tap runs its action; golden `model3d.png` = the demo `model3d` screen with the mug instead of the fox |
| `CarouselTest.kt` | T-106: swipes, slow drags, a page caught on its way, height, taps, live data and neighbors that must not move. Waits with sleep + looper + capture, as an animation plays only while frames are painted; golden `carousel.png` = the demo `carousel` screen |
| `TiltTest.kt` | T-107: a simulated accelerometer: shift, turn, sensor off for other screens, animations off. Two drawings between readings count as one here, so hold a position for several readings; goldens `tilt.png` (no sensor) and `tilt-moved.png` |
| `ReactionsTest.kt` | T-108: confetti from the touched spot, sounds counted with a listener in place of the player's `SoundEngine` (reflection), scrolling under the canvas, animations off; golden `reactions.png` |
| `CustomComponentTapTest.kt` | T-049/T-057 taps located via `ScreenDocument.layoutNodes()` (semantics descriptions on the tile/tap-area wrappers), never fixed coordinates — layout shifts (e.g. T-066 captions) must not break them |
| `src/test/screenshots/host.png` | Golden for the demo `host` screen (T-068) |
| `src/test/screenshots/sdk-error-slot.png` | Golden for the SDK's default error slot (`ComposeCastDefaults.Error`, T-059) |
| `src/test/screenshots/echo.png` | Golden for the dynamic `echo` screen rendered with `word=zażółć gęślą jaźń` (README image) |

## Rules (ADR 0006)

- Goldens are the source of truth for rendering correctness.
- **Every new component gets a screenshot test** — add it to this module.
- A visual change that is intentional: re-record with `./gradlew :compat-tests:recordRoborazziDebug`,
  **look at the PNGs**, then commit.
- Pixel tolerance: 0.02% (`changeThreshold = 0.0002f`) — covers edge anti-aliasing differences
  between macOS (recording) and Linux (CI verification).
- `GeneratedImage` is the fake `ImageLoader`; it produces a deterministic gradient so tests don't
  depend on the network.

## Commands

```bash
# Verify (CI default)
./gradlew :compat-tests:verifyRoborazziDebug

# Re-record after an intentional visual change
./gradlew :compat-tests:recordRoborazziDebug

# Diff images are written to
# compat-tests/build/outputs/roborazzi/*_compare.png on failure
```

## Dependencies

- `:server-app` (testImplementation) — `demoScreens()`, so README shows exactly what the server serves
- `:sdk-server` (testImplementation) — `ImageLoader`
- `:sdk-android` (testImplementation) — `ComposeCastScreen`, `ScreenDocument`, `ComposeCastFlow`
- `ktor-server-netty`, `activity-compose` (testImplementation) — the real server and Back for `ComposeCastFlowTest`
- Roborazzi, Robolectric, Compose Test

## Decisions

- Android library module with unit tests only (no main code); depends on `server-app` in test
  scope just for `demoScreens()`, so README shows exactly what the server serves.
- `changeThreshold = 0.0002` (0.02% of pixels): goldens are recorded on macOS, CI is Linux.
  Changing two words on a button is ~0.14%, so content changes are still caught (verified).
- Add a screen to the demo → add a `@Test` here and record. Current tests include `main`, `onboarding`,
  `actions` (one button per action type), `dashboard` + `dashboard-tablet` (T-047 canvas components at two widths), `echo` (dynamic: `capture(id, params)` uses
  `registry.render(id, RenderContext(params))`).
- The Material3 `TopAppBar` frame is not the subject: its status-bar inset differs between
  Robolectric and devices (and changed with Compose upgrades). When a diff appears, check whether
  the RC content itself moved/changed before re-recording.
