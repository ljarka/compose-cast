# Remote Compose — verified knowledge

Facts about `androidx.compose.remote` that compose-cast depends on, **with the version they were
verified on**. Update this file whenever you learn or re-verify something; on an RC upgrade go
through every section.

Current version: **1.0.0-alpha26** (catalog: `remote-compose` in `gradle/libs.versions.toml`).
Facts marked alpha23 were re-checked for alpha25 where the playbook says so (see "alpha23 → alpha25"
below), and alpha25 facts for alpha26 (see "alpha25 → alpha26"); the others are not known to have changed. **The alpha23 catalog baseline missed alpha24/25
additions** (text input, nested documents, 3D, …) — see the
[gap audit](#alpha24alpha25-gap-audit--beyond-the-alpha23-catalog-verified-2026-12-07) (2026-12-07).

---

## What It Is

Remote Compose is an AndroidX / Jetpack library that lets you write UI with Compose-style APIs but
**execute and render that UI in a different process**. The app creates a serialized UI document; a
**player** in a host process receives and renders it locally without calling back into the originating
app. Primary use cases designed by Google: App Widgets, Wear OS widgets.
compose-cast repurposes this for HTTP server-driven UI over a network.

### Three Stages

1. **Create** — `@RemoteComposable` functions run and record a compact, serialized UI document.
2. **Transport** — The document is passed to a host process (via IPC, HTTP, or any channel).
3. **Play** — A Remote Compose **player** in the host reads the document and handles layout, input,
   state, and animations locally — no calls back to the originating app.

---

## Official Higher-Level API (`@RemoteComposable`)

The official docs describe a **Compose DSL approach** using `@RemoteComposable` annotated functions
and a component library. This is exposed through the `remote-creation-compose` artifact (unused by
compose-cast today — requires Compose runtime at creation time).

### Why compose-cast uses the lower-level procedural API instead

**Verified (alpha23 POM + Gradle module metadata):** `remote-creation-compose` (`RemoteText`,
`RemoteBox`, `rememberMutableRemoteInt`, …) is published **only as an Android AAR** (single
`release` variant, no JVM/desktop variant) and depends on Android Compose `ui`, `foundation`,
`runtime`, `core-ktx`, `lifecycle-viewmodel`. It cannot run in the Ktor JVM server; using it would
mean rendering documents on an Android runtime (device, emulator, Robolectric/layoutlib in the
server) — not worth it, because the procedural DSL covers the same document operations, including
state (section below). compose-cast uses `remote-creation-core` + `remote-creation-jvm`
for server-side document creation — pure JVM, no Compose runtime dependency.

If Compose Multiplatform support for `remote-creation-compose` is confirmed in a future RC release,
evaluate migrating to the higher-level DSL (task: spike in Etap 1 or Etap 2 upgrade).

**Update (2026-12-07, published alpha25 module metadata):** the Android-only premise is
**superseded** — alpha24 enabled KMP (`jvmAndAndroidMain`) for `remote-creation-compose` (release
notes), and the published alpha25 `.module` lists `jvmApiElements-published` /
`jvmRuntimeElements-published` / `jvmSourcesElements-published` variants. Authoring documents with
the higher-level DSL on the JVM server is now possible to evaluate (it still needs a Compose
runtime at creation time). compose-cast stays on the procedural API until a spike says otherwise;
the procedural DSL also gained operations the table below missed (gap audit, 2026-12-07).

### State API — procedural (verified in `remote-creation-core` 1.0.0-alpha23 sources)

The state machinery of the official API **is available in the procedural `RcScope` DSL we already
use on the JVM** — no Compose runtime needed (answers T-008 questions 1–4):

| Need | Procedural API (`androidx.compose.remote.creation.dsl`) |
|---|---|
| Mutable state | `remoteInteger(v)`, `remoteNamedInteger(name, v)` (named = host can set it), `remoteBool(v)`, `remoteLong(v)` → `RcInteger` / `RcBool` (`RcScope.kt` ~l.531, 1362) |
| Change state on tap | `Modifier.onClick { setValue(variable, value or expression); hostAction(…) }` — local `ValueIntegerChange` ops and host actions can be combined in one click (`RcActionScope.kt`) |
| Branch on state | `StateLayout(stateIndex: RcInteger) { child0; child1; … }` (`RcScope.kt` l.53) |
| Adaptive layout | `CollapsibleColumn` / `CollapsibleRow` + `Modifier.vertical/horizontalCollapsiblePriority(p)` |
| Other | `runAction { }`, `impulse(…)`, `skip(…)` (conditional segments), `timeAttribute(…)` |

**Verified player behavior (T-008 PoC, alpha23 `StateLayout.java` + `ValueIntegerChangeActionOperation.java`):**
- Every direct child of `StateLayout` **must** be a `LayoutManager` (`Column`, `Row`, `Box`, …);
  `getLayout(idx)` throws `RuntimeException("Child is not a LayoutManager")` otherwise.
- Non-selected children have `mVisibility = Visibility.GONE` (`inflate()` calls
  `hideLayoutsOtherThan(currentLayoutIndex)`). `measure()`, `computeWrapSize()`, `layout()` and
  `onClick()` only delegate to `getLayout(currentLayoutIndex)` — collapsed/hidden branches take
  zero space and do not receive clicks.
- `StateLayout` does **not** implement `VariableSupport`: it reads
  `mRemoteComposeState.getInteger(mIndexId)` only inside `paint()`. On the first measure/layout/paint
  pass `currentLayoutIndex` and `measuredLayoutIndex` are `0` regardless of the initial integer
  value. Always initialize `remoteInteger(0)` and emit the initial state as child `0` and the
  toggled state as child `1` so frame 1 renders without a flash or second pass.
- `StateLayout.paint()` overrides `Component.paint()` without calling `super.paint()` /
  `paintingComponent()`, so: (a) it does **not** run `ComponentData` operations (`IntegerConstant`,
  `IntegerExpression`) placed directly inside `StateLayout` — declare `remoteInteger(0)` in the
  enclosing layout before `StateLayout`; and (b) it forgets `context.translate(mX, mY)`, painting at
  `(0, 0)` of its parent — always wrap `StateLayout` in a `Box(Modifier.fillMaxWidth())` so the `Box`
  carries the parent offset and `StateLayout` sits at `(0, 0)` inside the `Box`.
- `setValue(state, next)` emits `ValueIntegerChangeActionOperation(id, next)`, whose `runAction`
  calls `context.overrideInteger(id, next)` (`mIntegerOverride[id] = true`, so later
  `IntegerConstant.apply` calls on repaint do not reset it) and `RemoteComposeView.performClick()`
  calls `invalidate()`, triggering `StateLayout.paint()` → `invalidateMeasure()` locally on the
  device with zero host callbacks or network requests.

Also present but `@RestrictTo`: `creation/json/RemoteComposeJsonParser` — a low-level
JSON form of RC operations (resources, expressions, modifiers); not a replacement for the semantic
`ScreenDefinition` model ([ADR 0015](decisions/0015-screen-model-is-the-product.md)). What it can
and cannot do (fragments, patterns, no `image`): [RC JSON spike](#rc-json-remotecomposejsonparser--spike-for-custom-components-verified-alpha23-2026-11-26).

### Component catalog (from official docs, alpha23)

| Component | Type | Notes |
|---|---|---|
| `RemoteBox`, `RemoteRow`, `RemoteColumn` | Basic layout | Standard containers |
| `RemoteFitBox`, `RemoteCollapsibleRow`, `RemoteCollapsibleColumn` | Adaptive layout | Handle dynamic screen sizes |
| `RemoteMaterialTheme` | Theming | Color + typography for Wear OS |
| `RemoteCanvas` | Custom drawing | Records draw commands; runs on player host |
| `RemoteText` | Text | Accepts `RemoteString` for dynamic text |

### Procedural catalog — everything `RcScope` offers (verified in alpha23 sources, 2026-11-07)

Source: `remote-creation-core` `dsl/RcScope.kt`, `dsl/Modifier.kt`, `dsl/RcTypes.kt`; layout
managers in `remote-core/operations/layout/managers`, modifiers in `.../layout/modifiers`.
compose-cast tasks that expose each group: T-012…T-021 ([queue](tasks/README.md)).
**Baseline = alpha23**; alpha24/25 added operations and DSL functions not in this table — see the
[gap audit](#alpha24alpha25-gap-audit--beyond-the-alpha23-catalog-verified-2026-12-07).

**In `/play`** says how the group behaves on the community web player (rc-players 4.21.1): every screen linked from `main`
was opened, tapped and dragged in headless Chromium on 2026-12-26 (T-110) and compared with its golden. 5.1.0 behaves the
same (2027-01-02, [how it was compared](#community-players)).

| Group | API | Task | In `/play` | Demonstrated |
|---|---|---|---|---|
| Containers | `Box(h, v)`, `Column(h, vArrangement)`, `Row(hArrangement, v)`, `Spacer` | T-012 | works | `layouts` (layouts.png) |
| Flow | `Flow(h, v, maxItemsInEachRow, maxLines)` (wrapping row; `weight` in scope) | T-014 | works | `collections` (collections.png) |
| Adaptive | `FitBox`, `CollapsibleRow/Column` + `horizontal/verticalCollapsiblePriority` | T-015 | works; `fillFraction` with `minWidth`/`maxWidth` takes the fraction of the parent, Android of the widest allowed size (`adaptive`: 227 and 192 dp) | `adaptive` (adaptive-phone.png, adaptive-tablet.png) |
| State | `StateLayout(stateIndex)`, `remoteInteger/Bool/Float/NamedX`, `Modifier.visibility(RcInteger)`, `animationSpec`, `defineVisibilityAnimation` | done (T-008, T-017) | works | `onboarding` (onboarding.png), `interactive` (interactive.png), `controls` (controls.png, controls-dark.png) |
| Text by index | `remoteArrayOf(vararg String)`, `textLookup(list, RcFloat \| RcInteger)` (ops 146, 151, 153): the index is truncated to int and not range-checked; a new index loads the text again (alpha26 sources, T-103) | done (T-103) | works: plural forms (`dynamic`) | `dynamic` (`dynamic.png`), `PluralsPlayerTest` |
| Text | `Text(text \| RcText, color, fontSize, fontWeight, textAlign, overflow: Clip/Visible/Ellipsis/StartEllipsis/MiddleEllipsis, maxLines)`, `remoteTextStyle`, `Modifier.marquee`, `alignByBaseline` | T-013 | works; the font is a little wider, so lines may break elsewhere | `components` (components.png) |
| Image | `Image(image, contentDescription, contentScale: Fit/Crop/FillBounds/FillWidth/FillHeight/Inside/None, alpha)`, `Icon` (= Image, Fit) | T-013 | differs: an image without a height is lower (`main`), because our height comes from the window size, always 256 dp there | `collections`, `components` (collections.png, components.png) |
| Size / layout modifiers | `padding`, `size`, `width/height` (Float, RcFloat, dp), `fillMaxWidth/Height/Size(fraction)`, `fillParentMax*`, `wrapContent*`, `widthIn/heightIn`, `requiredWidthIn/HeightIn`, `weight` (Row/Column/Flow scopes), `offset`, `zIndex` | T-012, T-015, T-019 | works | `layouts`, `adaptive` (layouts.png, adaptive-phone.png); `offset`/`zIndex`: `effects` (behavior 37) |
| Decoration | `background(color \| RcColor)`, `clip(Shape)` (`RectShape`, `RoundedRectShape`, `CircleShape`), `border(width, corner, color, RcBorderShape: Rectangle/Circle/RoundedRectangle)`, `dynamicBorder` | T-012, T-013 | works | `components`, `layouts` (components.png, layouts.png) |
| Scroll | `verticalScroll(position)`, `horizontalScroll()`; stops on pages: behavior 42 | T-014, T-106 | works; differs: `carousel` scrolls freely and its dots stand still (behavior 42) | `collections` (collections.png), `carousel` (carousel.png) |
| Input | `onClick`, `onLongClick`, `onDoubleClick`, `onTouchDown/Up/Cancel`, `ripple()`, `performHaptic(RcHaptic)`, `addTouch` | T-019 | works with a mouse, long press and double tap too; no haptics | `actions` (onClick), `interactive` (`addTouch` slider); long-press/double-tap/ripple, haptics as host actions: `effects` (behavior 37); `addTouch` drag: T-022 |
| Actions in a click | `hostAction(name)`, `setValue(var, value \| expression)`, `runAction` | done / T-017 | works; `custom` shows a message, as on Android; host values keep their defaults (`host`) | `actions` (actions.png), `interactive`, `host` (host.png: `Action.Event` + value) |
| Effects | `graphicsLayer { scaleX/Y, alpha, rotationZ, translationX/Y }`, `drawWithContent` | T-019 | works; Android draws faded text fainter (`effects`) | `effects` (alpha, rotation, scale, translate; behavior 37); `drawWithContent`: not used |
| Accessibility | `semantics { contentDescription, role, text, stateDescription, enabled, clickable }` | T-016 | not checked | `main`/`collections` (image alt → contentDescription, button roles); explicit semantics fields: admin editor (T-016) |
| Theming (light/dark) | `writer.addThemedColor(group, 0, 0, lightArgb, darkArgb)` emits a `ColorTheme` op (`ComponentData` + `VariableProvider`) wrapped in `RcColor`; `RemoteComposePlayer.setTheme(THEME_LIGHT / THEME_DARK)` switches locally (must be set explicitly: `ColorTheme` checks `theme == -3` (`LIGHT`) and defaults `0` (`SYSTEM`) to dark). Note: `RcScope.remoteThemedColor(String, Int, String, Int)` uses the older `Theme` + `LoopOperation` path which does not emit `ColorTheme` and does not switch inside `writer.root { }`. Verified in alpha23 bytecode & Robolectric 2026-11-27. | done | works (`?theme=dark`), chosen when the page opens | compat `brand-colors.png` + `CustomComponentThemeTest` (light/dark); SDK `darkTheme` |
| Canvas | `Canvas { drawRect/Circle/Line/Arc/Sector/Oval/RoundRect/Path/TweenPath/TextAnchored/TextOnPath/TextOnCircle/Bitmap/ScaledBitmap }`, paint, shaders (gradients), paths (`remotePath`, `remoteXYPath`, `remotePolarPath`), `save/restore/scale/skew` | T-018 | works | `dashboard` (dashboard.png), `charts` (charts.png, charts-tablet.png, charts-dark.png), `custom` (custom.png) |
| Dynamic values | time (`hour()`, `minutes()`, `seconds()`, `dayOfMonth()`, `month()`, `Rc.Time.YEAR`, `INT_EPOCH_SECOND`, `timeAttribute`), `createTextFromFloat`/`RcTextFromFloatSpec` grouping, `textMerge`, `windowWidth/Height`, `apiLevel`, `FloatExpression` `ifElse` + `Modifier.visibility`, `addThemedColor` (`ColorTheme`), named colors/floats/texts (host-settable) | done (T-020) | works; differs: the window always reads 256 × 256 dp (so `showIf` picks the phone variant) and the RC API 0 | `dynamic` (dynamic.png, dynamic-dark.png, dynamic-tablet.png), `dashboard`, `interactive`, `host` |
| Native views | `Custom(config, properties)` layout; Android player hosts it via `RemoteComposePlayer.setCustomSupport(AndroidCustomContext)` (`remote-player-view`) | T-021 | not available: Android views | T-021 |
| Exotic | sensors (accelerometer, gyroscope, magnetometer, light), particles, sound (`addSound`, `playSound`), meshes, bitmap fonts, `defineMacro` (templates), `wakeIn` | T-107, T-108, T-022 | sensors: accepted, but read 0, so `tilt` stands still (behavior 43); particles work, but not after a click with no time between press and release; no sound | accelerometer: `tilt` (behavior 43); sound, particles: `modifier.sound`, `modifier.particles` (behavior 44); rest: T-022 |
| Text input (alpha25) | `TextInputLayout`/`EditableText` (op 60) + auto `AndroidTextInputSupport` | done (T-021) | differs: fields show no hint and cannot be edited; the page asks for the text in a dialog when an action uses it | `search` (`search.png`, `search-dark.png`), `TextInputTest` |
| Nested documents (alpha24) | `LAYOUT_RC_DOC`, `MAP_RC_DOC_VARIABLES`, `BinaryData`, `player.setRcResolver` | T-022 | not used yet | T-022 |
| Property bundles (alpha25) | `MODIFIER_PROPERTY_BUNDLE`, `PROPERTY_BUNDLE_LOOKUP` | — | not used | not applicable: dynamic values reverted upstream (alpha26-dev), no use case yet |
| Data maps & functions | `remoteDataMap`, `lookupText/Float/Int/Boolean`, `remoteFunction` | T-020 | not used yet | T-020 |
| Dispatched events | `Modifier.onEvent`, `MODIFIER_EVENT_HANDLER`, `EventManager` | T-022 | not used | not used (T-019 needed none; with drag in T-022) |
| Clip path (alpha25) | `MODIFIER_CLIP_PATH`, `RcScope.clipPath(RcPath)`, `PathShape` | T-018 | not used yet | T-018 |
| 3D scenes (alpha25) | `scene3D { }`, ops 110–120, `VECTOR_EXPRESSION`, `RcVec` | T-105 (`.glb` models: `model3d`); primitives, vectors and mesh expressions: T-022 | works, with limits ([3D scenes](#3d-scenes-verified-alpha26-2026-12-23-t-105)) | `model3d` (model3d.png); [3D scenes](#3d-scenes-verified-alpha26-2026-12-23-t-105) |
| Paths: relative/conic/AVD | `rMoveTo/rLineTo/rCubicTo/rQuadTo/rConicTo`, `conicTo`, `pathDash`, `parseAvdPathData` | T-018 | works (SVG paths) | `custom` (SVG paths `M L H C S Q A a Z`); relative/conic/AVD: T-018 |
| Particles / sound | `particlesLoopVec/particlesComparisonVec/particleIndex`, `remoteSound/remoteSoundExpression` | T-108, T-022 | particles work, no sound (`reactions`) | `reactions` (reactions.png); vectorized loops: T-022 |
| CustomComponent | `CustomComponent(config, modifier, properties, content)` | T-021 | not used yet | T-021 |
| Header tags | `docWidth/docHeight`, `densityBehavior`, `compress` | done (density, ADR 0004) | density: works | density: every document; compress/docWidth: not applicable yet (bandwidth/sizing opt-in, revisit with T-056) |

**There is no text-input operation** in alpha23 (no text field in `Rc.java`/`RcTypes.kt`; only
keyboard haptics) — text input/search needs a native view through `Custom` (T-021) or a
host-side overlay. **Superseded in alpha25**: `TextInputLayout`/`EditableText` + the View player's
auto-installed `AndroidTextInputSupport` (gap audit below); T-021's spike must evaluate RC text
input first. No lazy lists: `for` loops run at creation time, which is fine for us because
documents are rendered per request on the server.

### State API (symbolic references, not in-memory values)

```kotlin
// App code cannot read these values back — the player manages them on the host
val count = rememberMutableRemoteInt(0)
val color = rememberNamedRemoteColor("primary")
val label = rememberMutableRemoteString("")
```

### Actions and dynamic branching

```kotlin
// Declarative actions (instead of lambdas)
RemoteModifier.clickable(action)        // attach action to any element
RemoteModifier.background(remoteColor)  // dynamic styling from remote state

// Action types
valueChange(stateRef, newValue)         // update remote state on host
pendingIntentAction(pendingIntent)      // hand off to app/host
hostAction("name")                      // named callback → addActionCallback on player
combinedAction(action1, action2)        // sequence of actions

// Dynamic UI branching (instead of Kotlin if/when over remote state)
RemoteStateLayout(state) {              // maps state values to different UI slots
    on(0) { /* branch A */ }
    on(1) { /* branch B */ }
}
```

### Remote system context (use on host, not local app environment)

```kotlin
// Don't use LocalConfiguration / LocalDensity — they reflect app environment at recording time
// Use instead:
RemoteConfiguration   // resolves on host at runtime
RemoteDensity         // resolves on host at runtime
```

### Standard Compose vs Remote Compose comparison (official)

| Feature | Standard Compose | Remote Compose |
|---|---|---|
| Click events | In-process lambdas | Declarative `Action` objects |
| Conditional logic | Kotlin `if`/`when` over live state | `if`/`when` works for static state; dynamic → `RemoteStateLayout` |
| Loops | Standard `for`/`while` | `for`/`forEach` only over data known at record time |
| Execution host | App process | Launcher (AppWidget), Wear OS, or any player |
| State | Local memory values | Symbolic references (`rememberMutableRemoteInt()`) |
| Side effects | `LaunchedEffect` coroutines | Not available on host |

---

## Artifacts we use

| Artifact | Used in | Notes |
|---|---|---|
| `remote-creation-core`, `remote-creation-jvm` | `sdk-server` | JVM document creation (`createRcBuffer`, `RcScope`) |
| `remote-core` | `sdk-server`, `sdk-android` | format, `CoreDocument`, reader (`describe()`) |
| `remote-player-core`, `remote-player-view` | `sdk-android` | `RemoteComposePlayer` (View); minSdk 26 |

Also published (unused): `remote-creation` (aggregate), `remote-player-compose`,
`remote-creation-compose` (**KMP since alpha24: `jvm` + `android` variants**, module metadata
verified 2026-12-07), `remote-creation-android`, `remote-creation-expression`, `remote-testing`,
`remote-tooling-preview`, `remote-generator` (new in alpha25: `RemoteSerializationCodeGenerator`,
wire-bindings codegen).

**No iOS artifacts** (checked 2026-11-07, re-checked 2026-12-07: the alpha24 KMP move added
`jvm`/`android`, not iOS) → [ADR 0007](decisions/0007-ios-strategy-spike.md).

---

## How to research the API (do this instead of guessing)

```bash
V=1.0.0-alpha23; A=remote-core   # or remote-creation-core, remote-player-view, ...
curl -sfLO https://dl.google.com/android/maven2/androidx/compose/remote/$A/$V/$A-$V-sources.jar
unzip -q $A-$V-sources.jar -d $A
```
Put downloads in a scratch directory, not in the repo. Most behavior lives in `remote-core`
(`CoreDocument`, `operations/layout/managers/*`, `operations/layout/modifiers/*`, `Limits`).

**Better, when a local androidx clone exists** (owner's machine: `~/androidx`, a full clone of
github.com/androidx/androidx, 2026-12-05): all RC modules in one tree under `compose/remote/`, plus
what the jars lack — tests and `integration-tests`, `compose/remote/Documentation`
(`RemoteComposeWireFormat.md.html`, `TESTING_GUIDE.md`), the team's `compose/remote/AGENTS.md`, and
`git log`/`blame` for why something changed. **`androidx-main` is ahead of the release we use**: read the
release state, never the working tree. Agents may pull it to see newer changes (owner, 2026-12-05);
that is safe because reads go through a release commit, which a pull never moves.

```bash
cd ~/androidx && git pull --ff-only -q                              # agents may update it (owner 2026-12-05)
git log --format='%h %ad %s' --date=short -S '"1.0.0-alpha26"' -- libraryversions.toml   # key REMOTECOMPOSE; take the "Bump RC …" commit (Wear versions match too)
# the commit that bumps to the NEXT version, minus one, is the release: alpha25 = 4b0d353e601^
# (verified 2026-12-05: 69 remote-creation-core files identical to the published sources jar)
R=4b0d353e601^
git grep -n 'registerModifierParser("width"' $R -- compose/remote          # search the release
git show "${R}:compose/remote/remote-creation-core/src/main/java/androidx/compose/remote/creation/json/DefaultModifierParsers.java"   # ${R}: zsh reads $R:c as a modifier
git diff --stat $R androidx-main -- compose/remote                           # what the next alpha changes
```
Before an RC upgrade, check the diff between the two release commits and read it alongside the
[release notes](https://developer.android.com/jetpack/androidx/releases/compose-remote).
**Caveat (2026-12-07):** the bump-minus-one shortcut is only exact for `remote-creation-core`
(`diff -rq` vs the published alpha25 sources jar: 0 files). For **`remote-core` it is not the
release** (~50 files differ: the compositional-measure engine, `ComponentAnimation`, the Lean spec
etc. merged after the release cut) — read the published sources jar for core facts. The official
release notes also under-report the procedural API (alpha25 lists only clip-path while the jars
add text input, property bundles and more); the jars are the ground truth.

---

## Watching releases

RC is alpha and semantics change between releases (alpha20 → alpha23 changed density scaling).
Watch the [AndroidX release notes](https://developer.android.com/jetpack/androidx/releases/compose-remote):
`./scripts/check-rc-release.sh` compares our version with Google Maven; CI runs it every Monday
(`.github/workflows/rc-release-watch.yml`, a failed run = new release). Upgrade with
[the playbook](playbooks/upgrade-remote-compose.md), and record changed behaviors here with the version.

## API stability

All creation and player classes are `@RestrictTo(LIBRARY_GROUP)` (alpha20–alpha25) →
[ADR 0002](decisions/0002-confine-restricted-remote-compose-api.md).

### alpha23 → alpha25 (2026-12-03)

The release notes list only `remote-creation-compose` changes, but the procedural DSL we use
(`androidx.compose.remote.creation.dsl`, `RcScope`) changed too (alpha24 already broke 20 call
sites, alpha25 49). Mapping we applied (all in `sdk-server/.../render/`):

- Typed values instead of ints/core enums: `RcShape.roundedCorner(…)` (was `RoundedRectShape`),
  `RcBorderShape.*` (was `ShapeType`), `RcRole.*` / `RcSemanticsMode.*` (was `AccessibleComponent.*`),
  `RcEnterExitAnimation.*` (was `AnimationSpec.ANIMATION`), `RcMarqueeAnimationMode.Immediately` (was
  `0`), `RcTextFromFloatSpec.of(…)` (was `TextFromFloat` flag bits; same bits), border color as
  `Int.rcColor()` (`RcColorValue`).
- Moved/renamed: `Global { }` → `global { }`; `min`/`max`/`abs`/`cos` are top-level functions in the
  `dsl` package (were `RcScope` members); `Text(text, color: RcColor, …)` takes the color second,
  so a positional `Modifier` must be named; `remoteNamedBitmap(name, Any)` → `remoteNamedPlatformBitmap`
  (same `PlatformServices` path; the new `remoteNamedBitmap(name, w, h, bytes)` is another one).
- Now Kotlin-`internal` without a public replacement: the `RcColor(id)` constructor, `RcFloat.withWriter`
  / `toArray`, `Modifier.Element.applyTo`, `Modifier.toRecordingModifier`, positioning `.value`.
  Workarounds: `RcFloat(id)` without a writer (scope functions attach theirs); the slider's touch
  RPN written by hand from `toFloat()` ids; `RcColor` and `RecordingModifier` through their public
  bytecode methods by name (`RcInternals.kt`, two lookups); `spacedBy` rows/columns written with
  `writer.startRow/startColumn` and `RowLayout` codes (behavior 21).
- Re-verified in alpha25 sources: `ENABLE_IMAGE_URLS = false`, `CHECK_DATA_SIZE = true`,
  `addBitmapUrl` still 1×1, `DOCUMENT_API_LEVEL = 8`, `parseComponent` still package-private (bridge
  unchanged), path commands unchanged, the density-handling lines identical in all 18 files (ADR 0004
  table holds), `RowLayout` wrap measuring unchanged (behavior 21 holds; alignment now adds the
  `ScrollModifierOperation2` offset).
- Checked: `verify.sh` (all screenshot goldens pixel-identical), the preview renderer, and on the
  emulator the Maestro smoke/layouts/live flows. Both directions work: the alpha25 player plays
  alpha23 documents (an alpha23 server's screens on the emulator), and the alpha23 player (preview
  renderer image v0.9.1) draws the alpha25 server's `main`, `layouts` and `dashboard` correctly, so
  apps already installed need no update.

### alpha25 → alpha26 (2026-12-19)

Release notes: focus navigation (2D, `PropertyKeys` focus ids, TAB order), `createThemedRemoteColor`,
public `runRemoteDocumentComposeUiTest`, fixes for `StateLayout` partial relayout and
`DrawTextAnchored` `NaN`. No code change was needed in `sdk-server` or `sdk-android`: the creation
DSL we use is unchanged (the only `remote-creation-core` diffs are `RemoteComposeWriter` property
bundles and `PropertyBundleModifier`). Verified in the published sources jars (alpha25 vs alpha26):

- Unchanged: `ENABLE_IMAGE_URLS = false`, `CHECK_DATA_SIZE = true`, `addBitmapUrl` still 1×1,
  `HeightRcFloatModifier` still writes the expression first (`written()` stays), `DOCUMENT_API_LEVEL = 8`
  (alpha25 and alpha26 players are still told apart only by `X-Composecast-Player-Version`, ADR 0056),
  `parseComponent` package-private, path commands, `RcColor`/`toRecordingModifier` internals,
  `RcDocCreator` `RestrictTo` count, `RowLayout` wrap measuring (behavior 21).
- **Measure engine:** the release keeps `DEFAULT_MEASURE_TYPE = ENFORCE_CONSTRAINTS` (4);
  `COMPOSITIONAL_MEASURE` (5, new `CompositionalMeasurePolicy`/`CompositionalLinearMeasure`) is
  opt-in per document (`Header.FEATURE_MEASURE_VERSION`) and we do not opt in. Almost every layout
  diff is gated on `LayoutManager.isCompositionalMeasure(...)`: scroll clamping (behavior 31 holds),
  the ripple's local coordinates (behavior 27 holds), variable `spacedBy`, padding/weight listeners.
  Ungated: padding is sanitized (`PaddingModifierOperation.sanitizeValue`: negative or non-finite →
  0; we never write negative padding), `spacedBy` clamped to ≥ 0, z-index paint order cached.
- Density (ADR 0004): six of the 18 density files changed, all outside the constant/expression
  scaling lines; the table holds (new column alpha26 = alpha25).
- **Player clock** (`RemoteComposeView.computeFrameMillis`, behaviors 33c and 39): draw time is
  now fresh after idle; touch time is still stale, so `FreshClockPlayer` (ADR 0053) stays.
- Checked: every screenshot golden pixel-identical once the tests paint a second frame (behavior
  39); emulator (`Medium_Phone_API_37.0`): Maestro `smoke`, `layouts`, `live`, `gestures`, the
  `interactive` visibility toggle, a quick tap on the `controls` switch (slides over ~7 frames), a
  held press low on `main` (behavior 27: no circle under the finger, as on alpha25).

### alpha24/alpha25 gap audit — beyond the alpha23 catalog (verified 2026-12-07)

Method: opcode diff of the **published** `remote-core` sources jars (alpha23 → alpha24 → alpha25),
full `dsl/` package diff of `remote-creation-core`, `RemoteComposePlayer` public-API diff of
`remote-player-view`, RC JSON parser diff, Gradle module metadata. 18 new opcodes + the
`EVENT_ACTION` → `MODIFIER_EVENT_HANDLER` rename. **All new operations are registered in
`PROFILE_ANDROIDX_EXPERIMENTAL`**, so our existing profile `513` already permits them. None is
emitted by compose-cast yet; every feature below needs a PoC + goldens before use (rules 4–5).
"Since" = first release whose published jar contains the opcode; † = DSL-only addition, verified
present in alpha25 / absent in alpha23, not attributed to a specific release.

| Feature | Since | Ops / API | What it does |
|---|---|---|---|
| **Text input** | alpha25 | `LAYOUT_TEXT_INPUT = 60`; DSL `TextInputLayout(text: RcText, keyboardType, imeAction, singleLine, commitOnEveryKeystroke, maxLength, filter, hint, autoCorrect, capitalization, contentType, content)` + `EditableText(…)`; RC JSON `textinput` / `editabletext` | A box declaring a string user-editable; content is free (a `CoreText` bound to the same string places/styles the editor; hint painted when empty). Keyboard/IME values mirror Compose `KeyboardType`/`ImeAction`; filters digits/decimal/alphanumeric; `FLAG_COMMIT_ON_DONE` writes only on IME action/focus loss. **The View player auto-installs `AndroidTextInputSupport`** (`RemoteComposeView` sets it on the paint context at document setup): an `EditText` overlay on the host `FrameLayout`, styled from the text attrs, edits written back into the string data (every binding updates), dismissed on IME action / focus loss / outside touch. Without support the layout behaves like a box. Supersedes the "no text-input operation" note and the T-021 premise (`Custom` still needed for map/video/webview). |
| **Nested documents** | alpha24 | `LAYOUT_RC_DOC = 121`, `MAP_RC_DOC_VARIABLES = 122`, `BINARY_DATA = 41` (`TYPE_RAW`, `TYPE_RC_DOC`); `writer.rcDoc(url \| urlTextId, RecordingModifier)` (writer-level, no `RcScope` DSL); player `setRcResolver(RcResolver)` | `RcDocLayout` loads/measures/paints an embedded child `CoreDocument` and forwards its clicks/host actions. Bytes come from the host (`RcResolver.resolve(url): ByteArray?`, `null` = unavailable/not permitted) **or inline** as a `BinaryData TYPE_RC_DOC` blob. Parent↔child variable mappings: `MAP_FORWARD` / `MAP_REVERSE` / `MAP_BIDIRECTIONAL` / `MAP_HOST_ACTION`. `setRcResolver`/`getRcResolver` are the only new public `RemoteComposePlayer` methods alpha23→alpha25. Opportunity: sub-screens resolved through the SDK's fetch/cache, or inlined by the server. |
| **Property bundles** | alpha25 | `MODIFIER_PROPERTY_BUNDLE = 95`, `PROPERTY_BUNDLE_LOOKUP = 96`; `PropertyBundleModifier(bundleId, parentBundleId, propertyIds, values)` | Modifier carrying property id→value pairs (literal ints or `0x100000000L`-tagged variable ids); the lookup op resolves a property into an integer variable (or a default). Main (alpha26-dev) **reverted** dynamic variable values in bundles/lookup (`a1858d2098e`) — re-check on upgrade. |
| **Data maps & functions** | a24/25† | DSL `remoteDataMap { }` → `RcDataMap`, `lookupText/Float/Int/Boolean(key: String \| RcText)`, `remoteFunction((RcFloat) -> RcFloat)` | Typed key-value maps with **dynamic keys** (`RcText`) and reusable single-variable float functions. |
| **Event handler** | op alpha20, rename alpha24, DSL† | `EVENT_ACTION = 100` → `MODIFIER_EVENT_HANDLER = 100`; `Modifier.onEvent(type, filter, flags, dataIds, condition) { actions }`; `core/events/EventManager` | Dispatched events matched by type + metadata; payload indices mapped to float variables; optional RPN condition; nested actions. Who dispatches what needs a PoC. |
| **Clip path** | alpha25 | `MODIFIER_CLIP_PATH = 109`; `RcScope.clipPath(RcPath)`, `writer.addClipPathModifier`, `PathShape` | Clip to an arbitrary path (beyond Rect/RoundedRect; the only procedural "New Feature" in the official alpha25 notes). |
| **3D scenes** | opcodes alpha24, code alpha25 | ops 110–120 (`DEFINE_MESH_3D`, `SET_CAMERA_3D`, `MATRIX_3D_OP`, `DRAW_MESH_3D`, `PAINT_3D_STATE`, `SET_LIGHTS_3D`, `MESH_EXPRESSION_3D`, `SET_TEXTURE_3D`, `MESH_PRIMITIVE_3D`) + `VECTOR_EXPRESSION = 116`; DSL `scene3D { }` (`RcScene3DScope.kt`), `RcVec.kt` | Software 3D in `remote-core` (`operations/d3/*`, `Paint3DContext`): perspective/ortho cameras, ambient/directional/point lights, materials/textures, ~25 primitive builders (cube, sphere, torus, capsule, lathe, sweep, extruded path/arc/sector/…), mesh expressions (cylinder/sphere/surface/general). Composites onto the canvas; declared on `RcScope` (not only canvas scope) so it also works inside `particlesLoop`/`impulse` → **3D particle systems**. `@ExperimentalRemoteCreationApi`. |
| **Paths** | a24/25† | DSL `rMoveTo/rLineTo/rCubicTo/rQuadTo/rConicTo`, `conicTo`, `pathDash`/`dash`/`clearPathEffect`, `parseAvdPathData(+ToBase)` | Relative + conic path commands, dash effects, and an **AVD path-data parser** in the procedural DSL. The RC JSON `PathParser` is separate and still limited (spike note 10 unchanged). |
| **Particles / sound** | a24/25† | `addSound` → `remoteSound`, `soundExpression` → `remoteSoundExpression`; new `particleIndex`, `particlesLoopVec`, `particlesComparisonVec`, `particleValueArrays` | Vectorized particle loops/comparisons (T-022 group). |
| **CustomComponent** | a24/25† | `Custom(config, properties)` → `CustomComponent(config, modifier, properties: List<RcCustomProperty>, content)` | Native-view hosting now takes a modifier and children; `@ExperimentalRemoteCreationApi`. |
| **Document header tags** | a24/25† | `RcDocCreator`: `docWidth`/`docHeight` (intrinsic size, px or dp), `densityBehavior(RcDensityBehavior)`, `compress(enabled)` | `compress` = DEFLATE on the operations stream; players load compressed documents since alpha21 (release notes). Bandwidth opportunity for live frames (~8.4 KB/frame today, ADR 0029). |

**Measure engine — alpha26 watch (verified 2026-12-07):** the published alpha25 still defaults to
`ENFORCE_CONSTRAINTS` (`LayoutManager.DEFAULT_MEASURE_TYPE`, same as alpha23), so behaviors 9/21
hold; `Header.FEATURE_MEASURE_VERSION = 17` selects the engine per document. On `androidx-main`
(alpha26-dev, pulled 2026-12-07) the default is **`COMPOSITIONAL_MEASURE = 5`**: new
`CompositionalMeasurePolicy` / `CompositionalLinearMeasure`, `ComponentAnimation` + dynamic
relayout, and a **Lean 4 formal layout spec** (`remote-core/lean/`, oracle/property tests).
Post-cut fixes (`df416f25a7a`): GONE children skipped in BoxLayout, `resolveContentFrame()`
(Offset/`required*` centering on leaf/state containers), negative/non-finite padding sanitized,
animation alpha flash on mid-flight reversal, FitBox self-hidden candidate fallback, zIndex-aware
hit-testing, text/image intrinsics; plus lazy per-component state (`26d06001bbf`). **Expect
layout/paint/hit-test changes when upgrading to alpha26** — re-verify behaviors 9, 14, 15, 21 and
all goldens. **Outcome (2026-12-19, published alpha26):** the release did **not** switch the default
(`DEFAULT_MEASURE_TYPE` is still `ENFORCE_CONSTRAINTS`); the compositional engine ships opt-in, and
our documents keep the legacy engine (see "alpha25 → alpha26").

---

## Document versions

- `CoreDocument.DOCUMENT_API_LEVEL = 8` in alpha20, alpha23 and alpha25; header version 1.1.0.
- The writer accepts API levels 6–8 in general, but `Header.DOC_DENSITY_BEHAVIOR` (required for our
  DP-unit documents, [ADR 0004](decisions/0004-units-dp-and-sp.md)) requires API level 8+ in alpha23
  (`RemoteComposeWriter.filterAndValidateTags` throws `IllegalArgumentException` at levels 6–7).
  `RemoteComposeRenderer.MIN_API_LEVEL` is therefore `8` ([ADR 0021](decisions/0021-version-negotiation.md)).
- Operations are validated per level/profile at **creation** time (`Operations`,
  `RemoteComposeBuffer.setVersion`), so an unsupported op fails on the server.
- We write profile `RcProfiles.PROFILE_ANDROIDX` (512); the profile is stored in the header
  (`DOC_PROFILES`) and the reader needs it to know e.g. `CORE_TEXT`.

---

## Behaviors that bit us

1. **URL images** — disabled by default, 1x1 size check, synchronous load →
   [ADR 0003](decisions/0003-embed-images-server-side.md). Verified alpha20, alpha23.
2. **Density/units** — table per version in [ADR 0004](decisions/0004-units-dp-and-sp.md).
3. **`height(RcFloat)`** writes `Height(EXACT, 0.0)` unless the expression is written first
   (`written(...)` in the renderer). Verified alpha20, alpha23.
4. `HTag` header tags with `DOC_DENSITY_BEHAVIOR` are passed to `createRcBuffer(profile, *tags)`.
5. Host actions: `Modifier.onClick { hostAction("name") }` → player `addActionCallback { name, value }`.
   The name is a `TextData` UTF-8 string, max `Limits.MAX_STRING_SIZE = 4000` chars;
   `HostNamedActionOperation` also has an optional `valueId` (the callback's `value`). Verified alpha23.
6. `RcFloat` expressions are lazy; `toFloat()` writes them. Text font size accepts an expression
   (NaN-encoded id) and listens to its variables.
7. **`fontSize()`** — `FontTextSize.fontSize()` returns 14.0; use `fontSize() * value / 14` as a
   scale factor to approximate `sp` units. Verify this constant on every RC upgrade (silent failure
   risk: wrong text sizes without any error).
8. **`StateLayout` missing `(mX, mY)` translation & first-frame index 0** — `StateLayout.paint()`
   overrides `Component.paint()` without translating by `(mX, mY)` and without executing direct
   `ComponentData` children, and reads its state integer only in `paint()` (so frame 1 always
   measures/paints child `0`). Declare `remoteInteger(0)` before `StateLayout`, wrap `StateLayout`
   in a `Box`, and order children so child `0` is the initial state. Verified alpha23 (T-008).
9. **Modifier order / box model** (`LayoutComponent`, `BaseModernMeasurePolicy`,
   `ComponentModifiers` in `remote-core`): every `PaddingModifierOperation` is **summed** into the
   content inset regardless of position; the **first** `Width`/`Height` modifier wins; exact sizes
   include the padding, wrap = content + padding. Painting walks the modifier list in order and each
   padding translates the decorators after it, so clip/background/border **before** the padding cover
   the whole size. `weight` is a member of `RcRowScope`/`RcColumnScope` only (`Width(WEIGHT, w)`).
   Verified alpha23 (T-012, ADR 0020).
10. **`CircleShape` clip is silently dropped**: `ClipModifier.write` encodes only `RectShape` and
    `RoundedRectShape`. Use `RoundedRectShape` with a radius larger than half the size (the canvas
    clamps it into a circle/pill) — screenshot-verified. Verified alpha23 (T-012).
11. **Clickable containers merge their texts for accessibility**: a component with `onClick`
    exposes one node whose text is all descendant texts (and image descriptions) joined with spaces
    (`"Mountains Mountains Tap the card"`); children are not separate nodes. UI tests match a part
    (`tapOn: ".*Tap the card.*"` in Maestro). Verified alpha23 on the emulator (T-012).
12. `ImageLayout` wraps to the bitmap's pixel size and draws with `contentScale` inside its own
    clip; with `Fit` and a box of another aspect the image is letterboxed, so rounded corners show
    only where the image reaches them. Verified alpha23 (T-012).
13. **`Modifier.marquee` requires `velocity > 0`**: `MarqueeModifierOperation.paint()` computes
    `duration = delta / (density * mVelocity)` — `velocity = 0f` (the default in `DefaultModifierParsers`)
    produces `Infinity` / `NaN`. Pass a positive velocity in dp/s (e.g. `30f`). Verified alpha23 (T-013).
14. **`RcScope.Icon` has no tint**: `Icon(image, modifier, contentDescription)` delegates directly to
    `Image(..., contentScale = RcContentScale.Fit, alpha = 1f)`. Verified alpha23 (T-013).
15. **`Flow` (`LAYOUT_FLOW = 240`) requires `PROFILE_EXPERIMENTAL`**: `Operations.java` registers
    `LAYOUT_FLOW` (along with `LAYOUT_CUSTOM`, `MODIFIER_DIMENSION_CONSTRAINTS`, `MODIFIER_MULTI_CLICK`)
    in `createMapV7_Androidx_Experimental()`, not in `PROFILE_ANDROIDX` (`512`). Both
    `RemoteComposeRenderer.DEFAULT_PROFILES` and `ComposeCastClient` use
    `PROFILE_ANDROIDX or PROFILE_EXPERIMENTAL` (`513`). Verified alpha23 (T-014).
16. **`FitBoxLayout` & `CollapsibleRow/Column`** (`FitBoxLayout.java`, `CollapsiblePriority.java`):
    `FitBox` iterates children in order and shows the first whose min size / measured size fits
    `maxWidth` × `maxHeight` (`OVERRIDE_VISIBLE`, rest `OVERRIDE_GONE`). `CollapsiblePriority`
    defaults unprioritized children to `Float.MAX_VALUE`; lower priority numbers are dropped first
    when space runs out. Verified alpha23 (T-015).
17. **Accessibility semantics** (`AccessibleComponent.java`, `CoreSemantics.java`):
    `AccessibleComponent.Role` has `BUTTON`, `CHECKBOX`, `SWITCH`, `RADIO_BUTTON`, `TAB`, `IMAGE`,
    `DROPDOWN_LIST`, `PICKER`, `CAROUSEL`, `UNKNOWN` (there is no `HEADING` role in alpha23).
    `CoreSemantics.Mode.CLEAR_AND_SET` maps to `Modifier.clearAndSetSemantics {}` (used for
    `semantics.hidden = true`). Verified alpha23 (T-016).
18. **Named variables / float arrays are dropped inside layout containers**: `LayoutComponent.inflate()`
    keeps only operations implementing `ComponentData`. `NamedVariable` and `DataListFloat` do not,
    so `remoteNamedFloat/Text(...)` or `addNamedFloatArray(...)` written inside a `Column`/`Row`/`Box`
    silently lose their name (`player.namedFloats` is empty; `setUserLocalFloat` /
    `getNamedFloat` → `NoSuchElementException: Variable USER:x not found`). Inside a `Canvas` they
    survive. Declare them in **`Global { }`** (`RemoteComposeWriter.beginGlobal/endGlobal` moves
    the block in front of the root). Verified alpha23 (live dashboard PoC, 2026-11-24).
19. **`anim()` on an array element freezes it**: `arr[i].anim(d)` draws the first value and never
    follows later `DataListFloat` updates; plain `arr[i]` updates. `anim()` on a float expression
    (`(cpu * 360f).anim(0.8f)`) does animate old → new on every update (`FloatExpression`: a changed
    input sets the animation's initial value to the previous target). Verified alpha23 on the
    emulator (PoC, 2026-11-24).
20. **A data update does not re-measure**: a `TextData` replaced by `applyUpdate` keeps the width
    measured for the old text — a longer text is clipped (`"OK"` → `"De"`) and stays clipped in a
    wrap-content `Text`; with `Modifier.fillMaxWidth()` it is re-laid out shortly after (≈ next
    frames). Give live texts a fixed or full width. Verified alpha23 (Robolectric + emulator).
21. **A wrap-height row is measured against its visible width; spacers use it up**
    (`RowLayout.computeWrapSize`, `LegacyMeasurePolicy` / `BaseModernMeasurePolicy`, alpha23,
    2026-12-03): the height of a row whose height wraps is taken from one pass that measures the
    children one after another with `maxWidth = what the earlier children left of the visible
    width` (`currentMaxWidth -= m.getW()`), even with `horizontalScroll` (the scroll pass with
    `Float.MAX_VALUE` only lays out). Spacer boxes between children are children too, so `spacing`
    used up the width sooner and the columns past the screen edge, measured too narrow, made the
    row much taller (admin `allegro2`: spacing 12 → ≈70 dp of empty space under a story row, 0 →
    none). `ColumnLayout` is the same along the height. RC's own `spacedBy` (`RecordingModifier.spacedBy`,
    written by `startRow/startColumn`) is added only after that loop and places children exactly like a
    spacer (`tx += spacedBy`, gone children skipped), but `computeSize` ignores it when sharing space
    among `weight` children and the `space*` arrangements add it to their gap. The renderer uses
    `spacedBy` for plain rows/columns without weights and start/center/end arrangement
    (`Containers.kt`); goldens unchanged. Verified with the real player (preview renderer).
22. **An alpha-1 image is drawn with the paint an earlier canvas left behind**
    (`ImageLayout.paintingComponent`, alpha23 and alpha25, 2026-12-03): with `mOutAlpha == 1f` it calls
    `drawBitmap` with the current paint; only for another alpha does it `reset()` the paint and set
    black with that alpha. Canvases do not restore the paint, so a custom component whose last fill
    was `#00000000` (owner's `inpost` screen: an empty badge) made every later image on the screen
    invisible, on both players. The renderer writes images and icons with alpha `0.999`
    (`imageAlpha`, Images.kt), which `Utils.toARGB` still rounds to 255. Goldens unchanged;
    `ImageAfterCanvasTest` (compat-tests) fails without it.

21. **Equal texts share one id**: `RemoteComposeWriter.addText` returns the existing id for an
    identical string (`mState.dataGetId(text)`). If data makes two texts equal (or no longer
    equal) between renders, every later id shifts — a live data update is then impossible and a
    full document must be sent (ADR 0029: compare the structure, not assume it). Floats
    (`remoteFloat`) and float arrays (`remoteFloatArray`, own typed id space) are not de-duplicated.
    Verified alpha23 sources (T-047, 2026-11-24).

22. **Cross-component `TouchExpression` via `reserveFloatVariable()`**: `TouchExpression` implements
    `ComponentData` + `TouchListener`, so `LayoutComponent.inflate()` keeps it inside a `Canvas`
    and binds it to that component's bounds (`mScrLeft..mScrRight`, `mScrTop..mScrBottom`) —
    multiple sliders on one screen are hit-tested independently. Reserving a float id ahead of time
    (`writer.reserveFloatVariable()`, no `FloatConstant`) and emitting `addTouchExpression(id, ...)`
    inside the slider's `Canvas` lets sibling components rendered **above or below** the slider
    (e.g. `Gauge` arc, `Text` via `createTextFromFloat` + `textMerge`) read the exact same `RcFloat`
    id on frame 1 and on every drag frame with zero server round-trips. Both `touchPosX()` and
    `componentWidth()` are in canvas pixels, so delta mode (`STOP_INSTANTLY` / `STOP_NOTCHES_EVEN`)
    with `(touchPosX() / trackWidth) * range` tracks the finger 1:1 at any layout position and
    inside `verticalScroll`. `CoreDocument.applyUpdate` ignores `TouchExpression`, so live-screen
    data updates do not reset an active or finished drag. Verified alpha23 (Robolectric + emulator,
    2026-11-25).

23. **Dragging inside a scrollable container scrolls sibling scrollables too** (`Component.java`
    lines 1050–1070 & 1258–1275, `CoreDocument.java` line 2069 — verified in **alpha23, alpha24 and
    alpha25** sources; alpha25 line numbers from the published jar, 2026-12-07):
    `ScrollModifierOperation.onTouchDown` (296) registers its component unconditionally
    (`document.appliedTouchOperation`, 317), and `Component.onTouchDown` (1060) gates sibling
    `Component`s on `componentHandled` but **not its own `TouchHandler` ops** — so a touch on a
    child carousel registers both the child `Row` and the root scrollable `Column` in
    `CoreDocument.mAppliedTouchOperations`. On `touchDrag` (2079) every registered component gets
    `onTouchDrag(..., force = true)` (2084); `Component.onTouchDrag` (1266) skips `contains(x, y)`
    when forced and walks **all** children with force, and `ScrollModifierOperation.onTouchDrag`
    (357) has no hit test — it applies the delta on its own axis. Hence a horizontal drag on one
    carousel also scrolls every other horizontal scrollable in the vertical scroll (owner's
    `allegro2`: top stories row drag moves the bottom product row), and pulls the root vertical
    overscroll `EdgeEffect`. **Still present on `androidx-main` (alpha26-dev, `CoreDocument` 2088)**
    — not fixed upstream. No screen-level workaround keeps two scrollable carousels inside a
    vertical scroll: the force walk reaches every scrollable descendant; options are redesigning
    one carousel (grid/Flow, or paging via actions + visibility) or an upstream fix.
    **Upstream fix in progress (verified 2026-12-07):** the Pointer Input Refactor (bug 567170463,
    `go/rc-pointerinput`; issue tracker needs sign-in, evidence = commits) replaces the force walk
    with a hit-path router (`input/PointerInputRouter`, `HitPathTracker`); `ScrollModifierOperation2`
    takes a move only after touch slop along its own axis and yields when a descendant already took
    it (commit `a1965f5def2`, "a slider or a list inside a list wins"). Shipped in **alpha25** behind
    the header feature `FEATURE_UNIFIED_POINTER_INPUT` (default 0): with the flag on, the **same
    opcodes** (`MODIFIER_SCROLL = 226`, plus CLICK / TOUCH_EXPRESSION / MULTI_CLICK / RIPPLE) rebind
    to the `*2` readers (`Operations.createMapWithNewPointerInputOperations`), so existing documents
    opt in with `HTag(Header.FEATURE_UNIFIED_POINTER_INPUT, 1)` (RC JSON header name
    `unifiedPointerInput`). Opting in swaps **all** pointer ops, not just scroll — re-verify clicks,
    sliders (behaviors 22–23) and goldens before enabling it in the renderer.
    **T-073 PoC (2026-12-07; owner: "flaga globalnie, najwyżej wycofamy"):** the global flag was
    **reverted** after the PoC. In alpha25 the v2 path (a) repaints touch-bound merged text late:
    after a slider drag the gauge label showed `100` without the merged `%` until the next
    invalidation, while legacy repaints `100%` immediately (pixel proof via `InteractiveSliderTest`
    dumps); and (b) horizontal scroll did not engage at all under a Robolectric swipe (both
    carousels static; the slider's `TouchExpressionOperation2` drag worked, so dispatch itself
    functions). The cross-scroll fix itself stayed unconfirmed on device (emulator unavailable).
    Legacy dispatch stays; retry the flag on alpha26+ or when upstream matures (bug 567170463).
    Both v2 issues are upstream-report candidates.
    **alpha26 under Robolectric (2026-12-25, T-106): not reproduced.** Two galleries, or two carousels and a gallery,
    in a vertical scroll: only the touched one moves (`CarouselTest`). Not checked on a device.
24. **`remoteInteger(v)` deduplicates via `mState.cacheInteger(v)`** (verified alpha23, 2026-11-25):
    `RemoteComposeWriter.addInteger(value)` returns the same id for equal initial values, so two
    mutable state integers (e.g. two visibility groups starting `VISIBLE = 1`) would alias each
    other if created with `remoteInteger(1)`. Allocate mutable integer state with
    `remoteNamedInteger("vis:<id>", initial)` (`mState.createNextAvailableId()`), and toggle via
    `setValue(state, (state + 1) % 2)`.
25. **`animationTime()` alone does not schedule continuous repaints** (`RemoteComposeState.getOpsToUpdate`,
    verified alpha25 bytecode, 2026-12-03): `getOpsToUpdate` returns `1` (repaint every frame) only
    when `mVarListeners.get(1)` (`ID_CONTINUOUS_SEC`) is non-null; it never checks `ID_ANIMATION_TIME`
    (`30`). An expression using only `animationTime()` draws once at `t = 0` and freezes unless
    something also listens to `ID_CONTINUOUS_SEC` (`animationTime() + continuousSeconds() * 0f` in
    `ScreenValues.animatedFloat`) or uses `FloatAnimation` (`.anim(s)` / RC JSON `{"value": …, "anim": s}`).

26. **Host variable setters/getters are asymmetric, missing names throw on read, and setters don't invalidate the View**
    (verified alpha25 sources + T-068 Robolectric spike & `HostBridgeTest`, 2026-12-07):
    `player.setUserLocalString/Int/Float/Color(name, v)` prepend `"USER:"` themselves, but
    `getNamedString/Float(name)` take the **full declared name** (`getNamedString("USER:name")`) —
    `AndroidRemoteContext.getVariableId` throws `NoSuchElementException: Variable name not found`
    for unknown names (the getter's `id == -1 → null` path is dead code), whereas `setNamed*Override`
    silently ignores unknown names. `RemoteComposeView.setLocal*` calls `mDocument.invalidate()`
    but **not** `View.invalidate()`, so the caller must call `player.invalidate()` to trigger a
    repaint. `setUserLocalInt` writes to the integer map while `remoteNamedFloat` lives in the float
    map, so whole numbers for float-typed host variables must use `setUserLocalFloat(name, v.toFloat())`.
    With `player.invalidate()`, a host set updates the **played document in place**: bound text
    repaints without a second `setDocument` and `HostNamedActionOperation` carries the updated value
    back to `addActionCallback` (`HostBridgeTest`). Named variables must be declared at document
    level (`global { }`, behavior 18). The T-068 SDK bridge (`ComposeCastHostState`) hides all of this.
27. **Ripple: the click's ripple starts after the click; `Modifier.ripple()` is drawn in the wrong
    place** (verified on alpha25 published sources jar + owner's phone, InPost screen, 2026-12-10).
    `ClickModifierOperation` draws its own ripple (fixed `rgba(250,250,250,180)` → transparent,
    1 s, clipped to the component rect) only from `onClick`, i.e. on touch **up**, after the
    actions ran: a click that navigates replaces the screen first, so no feedback is ever visible
    (Compose's `clickable` shows the press on touch down). `Modifier.ripple()` (opcode 229,
    `RippleModifierOperation`, RC JSON `"ripple"`) starts on touch down, but with the default
    `FEATURE_TOUCH_VERSION = FIX_TOUCH_EVENT` `Component.onTouchDown` already passes
    component-local `(lx, ly)`, and `RippleModifierOperation.onTouchDown` subtracts
    `getLocationInWindow` **again**: the circle's centre is shifted up/left by the component's
    position in the document. Near the top-left it looks slightly off; lower down it lies outside
    the component and only a sliver (or nothing) shows (phone recordings: tile at ~250 px → centre
    on the top edge; tile at ~760 px → sliver). `androidx-main` only skips the second subtraction
    under `COMPOSITIONAL_MEASURE` (alpha26 default); the unified pointer path
    (`RippleModifierOperation2`, local coordinates, grows 300 ms / holds / fades 300 ms) needs
    `FEATURE_UNIFIED_POINTER_INPUT`, reverted in T-073. **Owner decision (2026-12-10): emit
    `ripple()` anyway** (every click: `applyAction`, expandable, designer tap areas) — touch-down
    feedback, misplaced on alpha25 and alpha26 (alpha26 kept the legacy measure default, so the fix under `COMPOSITIONAL_MEASURE` does not apply to our documents; re-verified 2026-12-19). `androidx-main` (alpha26-dev, 2026-12-10) still starts the
    click ripple on up (b/585818680 open), so `ripple()` stays needed; with the compositional
    default (our header sets no measure version) it lands under the finger — re-check on the phone
    at the alpha26 upgrade. Non-navigating clicks then show two ripples (down + after the click).
28. **Per-document 20 MB bitmap memory cap disables the player** (`Limits.MAX_BITMAP_MEMORY = 20 * 1024 * 1024`,
    `CoreDocument.calculateBitmapMemory`, `RemoteComposeView.setDocument`, verified alpha25
    published sources jar, 2026-12-13): `CoreDocument` sums `width * height * 4` across every
    `BitmapData` op in the document; if the total exceeds 20 MB, `RemoteComposeView` sets
    `mDisable = true` and draws only `"Bitmap memory <MB>MB!"` (integer division, so 20.1 MB prints
    `"Bitmap memory 20MB!"`). Five 1024×1024 AI-generated or high-res photos already cross 20 MB.
    `RemoteComposeRenderer` (`prepareDocumentImages` in `Images.kt`) scales a document's embedded
    images uniformly when their combined RGBA footprint would exceed 18 MB, keeping every screen
    below the player's limit while leaving smaller screens untouched.
29. **Client-side bitmap override via `setUserLocalBitmap` updates `BitmapData` dimensions**
    (`RemoteComposePlayer.setUserLocalBitmap`, `AndroidRemoteContext.overrideData` /
    `updateBitmapDataDimensions`, verified alpha25 published sources jar, 2026-12-14): overriding a
    `NamedVariable` of type `IMAGE_TYPE` named `USER:<name>` replaces the `Bitmap` and updates
    `BitmapData.setWidth/setHeight` without re-running `CoreDocument.calculateBitmapMemory()`.
    Used for Coil-based client image loading (ADR 0049); each unique URL must pass a distinct
    placeholder object to `storeBitmap` so `mState.dataGetId(image)` assigns separate bitmap ids.
30. **Themed gradient stops & `CanvasOperations` background under children** (verified alpha25
    published sources jar + Robolectric `GradientThemeTest`, 2026-12-14, T-018):
    - `RcPaintScope.linearGradient(…, colors: List<RcColor>)` and `radialGradient(…, List<RcColor>)`
      compute `dynamicColorMask` from `RcColor.id`, so `ColorTheme` IDs (`addThemedColor`) and
      literal `remoteColor(argb)` IDs can be mixed in one gradient and switch live on
      `player.setTheme(LIGHT / DARK)`. Paint must explicitly set `color(0xFFFFFFFF)` + `alpha(1f)`
      before drawing and `clearShader()` after so the shader does not leak.
    - `Modifier.drawWithContent` is ignored by layout managers in alpha25, and a child
      `Canvas(fillMaxSize)` / `Canvas(fillParentMaxSize)` inside a wrap-height `Box` expands the
      `Box` to the parent's full height (`BoxLayout.computeWrapSize`). Emitting `CanvasOperations`
      directly inside the `Box` (`writer.startCanvasOperations()` … `drawRect` …
      `drawComponentContent()` … `writer.endCanvasOperations()`, via `RcInternals.canvasOperations`)
      paints inside the `Box`'s clip bounds under its children without affecting wrap measurement.
31. **`ScrollModifierOperation.layout()` clamps max scroll to `lastChild.getY()` / `getX()`**
    (verified alpha25 published sources jar `ScrollModifierOperation.java` l.254–285, 2026-12-14):
    when `mTouchExpression != null` (always attached by `Modifier.verticalScroll()`), `layout()`
    sets `max = Math.min(lastChild.getY(), mMaxScrollY)` whenever `lastChild.getY() > 0`. On a
    screen whose root `Column` has a short top child (e.g. a 220 dp hero `Box`) followed by one
    tall body `Column`, vertical scroll stops at `220 dp` and bottom content cannot be reached.
    **No renderer workaround added** (owner decision 2026-12-14: keep `sdk-server` clean and
    re-check on the next RC upgrade; screen authors can avoid it by placing sections or a trailing
    `spacer` directly in top-level `components`).
32. **`StateLayout` cross-fades its branches by default; `animationId` is a shared-element key, not
    an on/off switch** (verified alpha25 sources `StateLayout.java` `paint`/`findAnimatedComponents`/
    `collapsePaintedComponents`/`layout`, `Component.paint`/`getPaintId`, `RemoteComposeBuffer.getComponentId`,
    `AnimationSpec`; emulator + Robolectric, 2026-12-18): every component starts with
    `AnimationSpec.DEFAULT` (`animationId = -1`, motion + visibility 300 ms, `FADE_IN`/`FADE_OUT`).
    On a state change the old branch's children fade out while the new ones fade in, painted on top
    of each other, so a switch/checkbox built as two branches "blinks" (owner, screen `radisson`).
    Any `animationId != -1` marks a component as **the same element in every state**: StateLayout
    collects them per id, paints the first state's copy when the copies are
    `suitableForTransition`, skips them in the exit pass, and `layout()` copies measures through
    `measure.get(animationId)`. So `animationSpec(animationId = 0)` on every branch (`445c63c`) did
    stop the blink but gave all branches of all controls one id: a toggle resized the segmented
    control and collapsed the button below it (fixed 2026-12-18, caught by
    `StatefulControlsTest` "toggling a switch keeps the rest of the layout"). Correct use: a
    **document-unique positive id per child, the same in each branch**, only on children that look
    the same in every state (labels, spacers). Generated component ids are negative
    (`getComponentId`: `mGeneratedComponentId--`), so ids from `writer.reserveFloatVariable()` never
    collide. `Stateful.kt` `sharedAcrossStates()`; the parts that differ (checkbox box, radio dot,
    segment pill) keep the default cross-fade. Re-check on upgrades.
33. **`anim()` on a bare variable never animates; the frame clock is stale after idle** (verified
    alpha25 sources `FloatExpression.updateVariables`/`apply`, `RemoteComposeView.onDraw`/
    `mFrameCallback`, `SpringStopEngine`; Robolectric frames + emulator screen recordings,
    2026-12-18). (a) `on.anim(s)` where `on` is a plain float variable (`FloatExpression = ([id])`)
    jumps straight to the new value when a click changes `on` (`setValue`, `ValueFloatChange`);
    the same variable inside an expression, `(on * 1 + 0).anim(s)`, animates. (b) `spring()` on that
    expression still jumps on the first change after load and animates only later ones: use the
    tween. (c) `RemoteComposeView` takes the animation time from `mFrameTimeNanos`, which only the
    `Choreographer` callback updates, and that runs only while something animates. The first draw
    after an idle period uses the old frame time, the next one the real time, so an animation that
    starts on that first draw is over at once. A finger tap lasts long enough for the ripple to
    wake the callback first, so the switch slides (checked with a 110–120 ms `input swipe`); an
    instant `adb shell input tap` still shows a jump. Upstream report candidate. **alpha26 (2026-12-19):**
    the draw side is fixed (`mFrameTimeNanos` is reset to 0 when nothing animates, and
    `computeFrameMillis` uses the current clock then); the touch side below is not (ADR 0053). Touch actions
    (`onTouchDown`) are worse: `doc.touchDown(mARContext, …)` records the change with the context's
    animation time from the last draw, so a press animation jumped even with a ripple. Fixed on our
    side by `sdk-android` `FreshClockPlayer` (ADR 0053): on `ACTION_DOWN` it sets `mFrameTimeNanos`
    and the context's animation time to now (logcat: stale by 3.6–4.1 s before; next vsync 5 ms
    after the new value; the press value then animates 0 → 0.09 → 0.59 → 0.88 → 1 in ≈ 190 ms). A control without
    a ripple needs its own wake-up: any animated value that changes on touch down does it (its
    first draw asks for a repaint, which posts the callback), e.g. the switch thumb growing while
    pressed (`onTouchDown`/`onTouchUp`/`onTouchCancel` setting a float). Without it the switch
    jumped even on a 120 ms press (emulator, 2026-12-18). (d) Where the animated expression lives:
    in `Global { }` it keeps animating (a top-level op that `apply()` marks dirty is re-applied on
    every paint, `CoreDocument` paint loop), so canvases in several `StateLayout` branches can all
    draw the same running value (checkbox, radio). An `anim()` written inside a canvas is that
    canvas's own expression: a copy per branch starts at the target when its branch appears.
    Drawing: thumb x lerp, `ColorExpression` `tween(outline, active, progress)` =
    `writer.addColorExpression(id, id, progress)`, `paint { alpha(RcFloat) }` for fades (the same
    technique as Wear `remote-material3` alpha18 `RemoteSelectionButton`). (e) Colors can follow an animated value too:
    a `ColorExpression` in `Global { }` that reads theme color ids written later inside the root
    still works (it listens to them: `loadColor` → `updateColor` → listeners), so a `Text` can take
    `tween(idle, active, 1 - min(|position - i|, 1))` as its color (tab and segment labels). (f) To
    paint behind a wrap-height `Box`'s children use `canvasOperations` (`RcInternals.kt`), and call
    `drawComponentContent()` at its end, or the children are not drawn at all; a child
    `Canvas(fillMaxSize)` stretched the segmented control to the whole screen. (g) There is no "no
    animation" `AnimationSpec` (`ANIMATION` = fades, slides, rotate, particle, custom) and
    `animationId = 0` breaks layout (behavior 32): `animationSpec(visibilityDuration = 1f)` makes a
    branch swap practically instant; a single frame with both copies can still show (tab bodies,
    emulator 2026-12-18).
34. **A click can write an expression of the value itself; equal float constants share one id**
    (verified alpha25 sources `RcActionScope.setValue(RcFloat, RcFloat)` →
    `ValueFloatExpressionChange`, `ValueFloatExpressionChangeActionOperation.runAction` →
    `CoreDocument.evaluateFloatExpression` → `overrideFloat`, `RemoteComposeWriter.addFloatConstant`
    → `mState.cacheFloat`; emulator + `StepperTest`, 2026-12-18). (a) `onClick { setValue(v,
    min(v + step, max)) }` evaluates the expression at the click, from the current `v`, and writes the
    result: a stepper needs no state of its own. The expression must be a committed
    `FloatExpression` (`flush()`, written in `Global { }` before the action that names it), or the
    lookup in `mFloatExpressions` finds nothing and the click does nothing. (b) `remoteFloat(0f)`
    returns the same id as every other `remoteFloat(0f)` of the document (like `remoteInteger`,
    behavior 24): a float the device writes (`setValue`, a screen value bound to a switch, stepper)
    must be a `remoteNamedFloat`, or the write also moves every canvas `zero`. Screen values are
    named `value:<name>` since 2026-12-18. (c) Long chained expressions fail at render time
    (`RuntimeException: … to long`): commit the steps (`flush()`), e.g. the segmented ring's radius,
    gap angle and each segment's start. (d) A zero sweep `drawArc` with a round cap draws nothing (an
    empty segment shows no dot, emulator 2026-12-18), as Wear `remote-material3` alpha18 notes.
35. **Widths can follow an animated value; `componentWidth()` inside a row is the row's width**
    (verified alpha25 `RemoteComposeWriter.addComponentWidthValue` = `ComponentValue` of
    `getLastComponentId()`, the component just started; Wear `remote-material3` alpha18
    `RemoteButtonGroup`; emulator screen recording, 2026-12-18). Read right after `startRow`, it is
    the row's measured width in pixels (`/ density()` = dp), so children can share it by
    `Modifier.width(expression in dp)` (`written(…)`, or the width is `EXACT 0`). The player
    re-measures as an animated press value changes the expression; a size change is otherwise
    smoothed by the layout's own motion animation, so the children get
    `animationSpec(motionDuration = 1f)` (Wear turns it off). Measured: the pressed end button
    grows in 2 frames at 30 fps (0.12 s tween) and returns over ≈ 10 frames (0.35 s): `max` of a fast
    and a slow `anim()` of the same target gives a quick press and a slow release.
36. **Time variables, `TimeAttribute`, `ConditionalOperations`, and `ID_API_LEVEL`** (verified
    alpha25 published sources jar `RemoteClock.java`, `TimeVariables.java`, `TimeAttribute.java`,
    `ConditionalOperations.java`, `CoreDocument.java`, `RemoteComposeState.java`, `Component.java`;
    Robolectric `DynamicValuesTest` + API 37 emulator, 2026-12-18, T-020, ADR 0054):
    - Time system variables: `ID_TIME_IN_HR` is `0..23`, `ID_TIME_IN_MIN` is `hour * 60 + minute`
      (so minute-of-hour is `minutes() - hour() * 60`), `ID_TIME_IN_SEC` is `minute * 60 + second`
      (second-of-minute is `seconds() - minuteOfHour * 60`), `ID_CALENDAR_MONTH` is `1..12`,
      `ID_DAY_OF_MONTH` is `1..31`, `ID_YEAR` is the full year, and `ID_EPOCH_SECOND` is 32-bit
      Unix epoch seconds (`Rc.Time.INT_EPOCH_SECOND`). Listening to `ID_TIME_IN_MIN` or
      `ID_TIME_IN_SEC` schedules exact boundary repaints via `RemoteComposeState.getOpsToUpdate()`.
    - `ID_API_LEVEL` is `CoreDocument.DOCUMENT_API_LEVEL + BUILD` (`8.0f` on alpha25) — **not**
      Android's `Build.VERSION.SDK_INT`.
    - `TimeAttribute` and `ConditionalOperations` extend `PaintOperation` and do **not** implement
      `ComponentData`, so `LayoutComponent.inflate()` silently drops them inside `Column`/`Row`/`Box`.
      Even in `global { }`, `TimeAttribute.paint()` runs in the paint loop *after* `CoreDocument.paint`
      already laid out the tree (so a countdown measured as `0d 00:00:00` clipped on frame 1) and
      *after* `updateOps()` (so `wakeIn(1f)` missed frame-1 scheduling unless `ID_TIME_IN_SEC` also
      had a listener). Computing countdowns in `global { }` via `IntegerExpression` over
      `Rc.Time.INT_EPOCH_SECOND` (+ dummy `seconds() * 0f` listener) evaluates before layout with
      exact 1-second integer precision until 2038 (avoiding float32's ~194-day precision limit);
      `RemoteComposeState.updateInteger` mirrors every integer id into `mFloatMap[id]` for
      `TextFromFloat`.
    - `RemoteComposeState.updateFloat(id, value)` mirrors `(int) value` into `mIntegerMap[id]` and
      notifies listeners, so `FloatExpression` (`ifElse`) in `global { }` drives
      `ComponentVisibilityOperation` (`modifier.showIf`) in `DATA` mode and before every layout pass
      (frame 1 + live resize) without `ConditionalOperations` paint-order lag.
37. **Long-press, double-tap, haptics, `graphicsLayer`, `offset`, `zIndex`** (verified alpha25
    published sources `MultiClickModifier.java`, `RemoteComposeView.java`, `HapticFeedback.java`,
    `HapticSupport.java`, `GraphicsLayerModifierOperation.java`, `AnimatableValue.java`,
    `OffsetModifierOperation.java`, `ZIndexModifierOperation.java`, `LayoutComponent.java`,
    `AndroidPaintContext.java`; API 37 emulator + Robolectric `GesturesTest`, 2026-12-19, T-019,
    ADR 0055):
    - `onClick` / `onLongClick` / `onDoubleClick` are `MultiClickModifier` click types 0/1/2 on one
      component. `RemoteComposeView` detects long press (`ViewConfiguration.getLongPressTimeout()`,
      fired from the frame loop while held) and double tap (`getDoubleTapTimeout()`, slop) unless the
      header sets `FEATURE_CLICK_VERSION = 1`. **The first tap of a double tap runs `onClick`**, the
      second runs `onDoubleClick` (emulator: `custom:tap` then `custom:double-tap` 128 ms apart).
    - The player adds its own haptic per gesture: `hapticEffect(3)` (`KEYBOARD_TAP`) after a click or
      double click, `hapticEffect(0)` (`NO_HAPTICS`) after a long press.
    - `performHaptic` writes `HapticFeedback`, which is **not** an `ActionOperation`; click modifiers
      run only action operations, so it can't fire with a gesture (the `RcActionScope` has no
      haptic either). compose-cast sends `haptic:<kind>` host actions instead (ADR 0055).
    - `graphicsLayer` = a `RenderNode` per component (`startGraphicsLayer(w, h)`, **API 29+, no
      version check**), clipped to the component's bounds; pivot defaults to the center (no
      transform origin written); `translationX/Y` are **pixels** (no density scaling, unlike
      `offset`); alpha/rotation/scale apply to background, border and children.
    - Layer attributes are read (`fillInAttributes`) **before** the modifiers' `paint()` evaluates
      them: an expression value (e.g. `density() * dp`) is `0` on the first paint. `zIndex` likewise:
      `ZIndexModifierOperation.getValue()` is the value of the last paint, so the parent sorts with
      zeros on frame 1. A device always paints again after load (emulator: correct 0.4 s after a
      reload); a single-frame Robolectric capture does not, so goldens paint twice.
    - `zIndex` sorts siblings with `(int) (a.getZIndex() - b.getZIndex())`: differences below 1 do not
      reorder. `offset` is paint-only (`layout()` empty; dp scaled by density under
      `DENSITY_BEHAVIOR_DP`), so it moves neither layout nor touch area; inside a layer it would be
      clipped.
38. **Native RC text input (`TextInputLayout`, op 60) and alpha23 compatibility** (verified alpha25
    published sources `TextInputLayout.java`, `TextInputSession.java`, `AndroidTextInputSupport.java`,
    `RemoteComposeView.java`, `HostNamedActionOperation.java`, `RcScope.kt`, `RcTypes.kt`;
    Robolectric `TextInputTest` + `search.png`/`search-dark.png`, 2026-12-19, T-021, ADR 0056):
    - `TextInputLayout` (op 60, `LAYOUT_TEXT_INPUT`) wraps free content (e.g. a `Text` bound to the
      same `remoteNamedText("input:<name>", initial)` declared in `global { }`). The View player
      auto-installs `AndroidTextInputSupport`: tapping mounts an `EditText` overlay styled from the
      bound `CoreText` (`color`, `fontSize`, `fontWeight`, `textAlign`, `padding`, hint = 40% alpha
      of text color), writing edits back into `RemoteComposeState` on every keystroke (or on done/blur
      with `FLAG_COMMIT_ON_DONE`).
    - **Content is pinned to the box top and the hint follows the text**: the constructor passes
      `BoxLayout.TOP` as the content's vertical positioning (not a wire attribute), and `paintHint`
      draws the hint at `text.getY() + text.getPaddingTop()` — so no screen-JSON modifier can
      vertically center the hint or the text. `renderTextField` centers single-line fields with an
      explicit dp height by wrapping the bound text in a `Row(vertical = Center)` that fills the box
      (the player finds the bound text nested anywhere, `findTextComponent`); verified alpha26
      (Robolectric `build/scratch/centered-hint.png` probe): hint, entered text and the editor
      overlay center together. A `fillMaxSize` container on a **wrap**-height field blows the box up
      to the viewport instead (the same probe caught it), hence the dp-height condition.
    - Touching outside the `EditText` (e.g. a Search/Submit button) triggers
      `AndroidTextInputSupport.onTouchDown` → `dismiss(true)` → `session.setText(...)` **before**
      the button's click runs, and returns `false` so the button still receives the tap.
    - Pressing the IME action key (Done/Search/Go) only commits and dismisses the editor; it does
      not fire a host action. Submitting uses an explicit button bound to `{{inputs.<name>}}`,
      resolved by `sdk-android` via `player.getNamedString("input:<name>")`.
    - Live data updates (`applyUpdate`) replace `TextData` by id in `mARContext`; while an editor is
      open the `EditText` retains its text and writes it back on `dismiss(true)`.
    - **Alpha23 incompatibility**: `RemoteComposeBuffer` throws on unknown opcodes, and both alpha23
      and alpha25 report `DOCUMENT_API_LEVEL = 8`. The server gates `TextField` screens on
      `X-Composecast-Player-Version` (`>= 1.0.0-alpha25`), returning HTTP `426` to older/legacy
      clients (ADR 0056).

39. **The alpha26 player paints its first frame before the measured layout is applied; its time
    mixes two clocks** (verified alpha26 published sources `RemoteComposeView.java`, Robolectric
    bounds dump + screenshot tests, 2026-12-19). Under Robolectric the first captured frame of
    `main` drew the hero image's box ~3× too tall and the `news` template's root without its padding,
    although the measured bounds (`Component.getX/Y/Width/Height`, walked from
    `getRootLayoutComponent()`) were identical to alpha25. One more paint shows the alpha25 picture
    pixel for pixel; a device always paints several frames (emulator: no glitch visible), so the
    screenshot tests paint twice before capturing (`DemoScreensScreenshotTest`,
    `TemplatesScreenshotTest`). The player's time is now `computeFrameMillis`:
    `System.currentTimeMillis()` shifted by `(mFrameTimeNanos - nanoTime)`. Robolectric's
    Choreographer frame times use another time base, so a test that waits with `Thread.sleep` for an
    animation to end must also advance the looper and poll (`AnimatedVisibilityTest.bluePixelsWhen`).

40. **A `wrap` text bound to a host variable re-measures on a device, but not under Robolectric**
    (verified alpha26, 2026-12-19, T-085 spike: published `remote-core` sources + emulator + a scratch
    `compat-tests` probe). `CoreText.updateVariables` calls `invalidateMeasure()` when the text
    changes, and on the emulator a `wrap` text set from `ComposeCastHostState` grows and moves its
    siblings (`[Ada]` → `[Ada Lovelace Kowalska]`, `0` → `12`). Under Robolectric
    `captureToImage` keeps the size measured at load, even after two paints: an empty default draws
    a 1-px sliver, and `"two\nlines"` draws one line. Screenshot tests of host-bound texts need
    non-empty defaults or values set before the first frame. Also from the same spike: **RC has no
    lazy list, and cost grows with rows, not with named variables**. 500 static cards scroll as
    badly as 500 cards bound to 1500 `USER:` variables (emulator gfxinfo p90 ≈ 120 ms), while 200
    cards scroll at p90 ≈ 38 ms. Numbers: [T-085](tasks/T-085-host-lists-local-data.md).
    **The same holds for visibility** (T-085 implementation, alpha26): a `showIf` whose
    `global { }` `FloatExpression` reads a `USER:` float hides/shows rows in place on the emulator
    (`setList` 3 → 200 → 0 rows, the `empty` text back), but Robolectric keeps the visibility from
    the first layout. Host values set **before** the first frame are laid out correctly under
    Robolectric too (`HostListTest`). Unrelated UI-test trap found on the way: when a `textField`'s
    semantics description equals its visible label text, Maestro `tapOn` hits the label, no editor
    opens and `inputText` goes nowhere (use `"<label> field"`); Maestro `hideKeyboard` sends BACK
    (pops the screen), so commit an RC editor by tapping a label instead.

41. **Every endless animation slows down to about 8 frames a second after 3 seconds** (verified alpha26,
    2026-12-23, T-105: published `Limiter.java`, `Limits.java`, `RemoteComposeView.java` + emulator). The View
    player draws at most 60 frames a second and at most 10 on average over 10 s
    (`Limits.DEFAULT_MAX_AVG_FPS`): after 100 frames in that window every repaint waits 100 ms. A touch
    empties the window (`touchBoost`). Measured with a screen value that `animate`s in a loop and turns a 3D
    model, frames in consecutive seconds: 28, 30, 30, 13, 8, 8, 8, 7. It holds for every loop (`values` with
    `animate`, T-020), not only for 3D. `RemoteComposePlayer.setMaxAvgFps` raises it, but every new document
    sets it back to the default (`setDefaultMaxAvgFps`: a static field, so for all players of the app).
    `sdk-android` changes neither.

42. **Stopping a scroll on pages: what `TouchExpression` does and what the web player refuses** (verified alpha26,
    2026-12-25, T-106: published `TouchExpression`, `VelocityEasing`, `ScrollModifierOperation`, `BoxLayout`,
    `BaseModernMeasurePolicy` + the real player under Robolectric + rc-players 4.21.1 in Chromium). Used by `carousel`.
    - The target of a released drag is `position + velocity / 2`. `STOP_NOTCHES_EVEN` therefore skips pages on a quick
      swipe. `STOP_NOTCHES_SINGLE_EVEN` limits it to one notch from the value at touch down, so a page caught while it
      moves rests between two pages. Bounds that are expressions of the position (`min` = the page before, `max` = the
      page after, one notch between them) do both right.
    - Settling takes `distance / 14` seconds, at most 2 (`maxTime * distance / (2 * maxVelocity)`, defaults 1 and 7): in
      pixels always 2 s. Either pass an easing `{0, maxTime, maxAcceleration, maxVelocity}` or let the finger move a value
      in small units and compute the pixels from it: `ScrollModifierOperation` reads its position from any variable.
    - Expressions of such a position are re-evaluated when written in `global { }`, not inside a layout's content.
    - `RcFloat(id)` has no writer. An expression made only of such ids and numbers is **not written and reads as 0**,
      without an error; start it with a value that has a writer.
    - `horizontalScroll(position, notches)` puts the notches at `content width / notches` and so ignores spacing.
    - `fillParentMaxWidth` gives a child the visible width, but the child's content is measured with the scroll's
      unlimited width: a card inside is as wide as the row, a centered label is out of view.
    - Height: see behavior 21. A `Box` instead of a row measures each child at the full visible width, and
      `computePosition { x = … }` places it, for touches too (`offset` does not). The scroll is as long as the widest child,
      so an empty last child has the total width; it is last because the scroll ends at the last child's `x` when that is
      above 0.
    - `ComponentValue` widths arrive a few frames late, so sizes made of them need a good first value.
    - **Web player**: it refuses the whole document for a custom easing ("custom velocity easing is not implemented") and for
      `INTRINSIC_MIN` ("dimension type 4 is not implemented"). It accepts `computePosition`. When the scroll's position is
      not the touch expression's own variable, it scrolls freely and never updates that variable.

43. **Sensors and graphics layers** (verified alpha26, 2026-12-25, T-107: published `SensorSupport`, `RemoteComposeView`,
    `RemoteComposeState`, `AndroidPaintContext`, `AnimatableValue`, `LayoutComponent` + the real player under Robolectric +
    rc-players 4.21.1 in Chromium). Used by `modifier.tilt`.
    - The player listens to a sensor only when the document reads it (`ID_ACCELERATION_X`… have listeners), with
      `SENSOR_DELAY_NORMAL` (5 a second). `setExternalFloat` marks the listeners dirty but **does not invalidate the view**:
      nothing moves until something else draws. Values are in the phone's axes, not the screen's.
    - `overrideFloat(id, value)` keeps later `loadFloat` calls (the player's own readings) out, but only when the value
      differs from the current one.
    - Without a sensor all axes read 0. A phone at rest never does (gravity), which tells the two apart. No permission needed.
    - **Layers do not nest.** `AndroidPaintContext` has one `mNode`: a `graphicsLayer` inside another ends in a
      `NullPointerException` and the player shows its error screen instead of the document. Validation refuses it.
    - `graphicsLayer { }` has no `rotationX`/`rotationY`/`cameraDistance`, although the operation and the player do; reached
      through the `Map` overload (`RcInternals.kt`).
    - A layer attribute bound to a variable: used as evaluated in the previous drawing (behavior 37). When it has not changed for
      300 ms, the next change starts an animation that a further change cancels, and after a second such pause the old target is
      shown for one frame. A value that changes at least every 300 ms avoids it.
    - `canvasOperations` of a component are painted **before** its own layer starts, so its canvas neither fades nor turns; put
      the layer on a box around it.
    - The web player accepts all of this; the sensors read 0 there.
44. **Sound, particles and impulses** (verified alpha26, 2026-12-25, T-108: published `ImpulseOperation`, `ParticlesLoop`,
    `PlaySound`, `SoundSupport`, `FloatExpression`, `CoreDocument` + the real player under Robolectric + rc-players 4.21.1 in
    Chromium). Used by `modifier.sound` and `modifier.particles`. The operations exist since alpha23.
    - `playSound` is **not an action**: inside `onClick` it does nothing. `setValue(start, expression)` in a click evaluates
      the expression at that moment, so `animationTime()` gives the start of an `impulse`, `touchPosX()`/`touchPosY()` the spot.
    - `impulse(duration, start) { a; process { b } }` runs `a` on the first drawing in `start..start+duration` and `b` on the
      later ones. It runs `a` again only after a drawing **outside** that window; a second start within it is not noticed.
    - An impulse **does not ask for frames**, a `particlesLoop` does, also an empty one. Without one in `a` *and* in `b` the
      second drawing may never come (a ripple hides this).
    - At rest `animationTime()` stands still until the next frame. `FreshClockPlayer` corrects it on touch down; the web player
      does not, so a start taken from it was seconds old and the impulse over at once. Drawing frames while the finger is down fixes
      it in both.
    - A particle loop cannot change the paint per particle: one system for each color. Particles that keep constants and compute
      their place from the time need no restart.
    - `remoteSound` takes WAV or `SC` data (11-byte header, 16-bit little-endian samples). Only 16-bit mono is resampled to the
      phone's rate. Android plays it as `USAGE_ASSISTANCE_SONIFICATION`. `remoteSoundExpression` is one tone at full loudness.
    - A `Canvas` over a scrolling column takes neither taps nor drags.

## RC JSON (`RemoteComposeJsonParser`) — spike for custom components (verified alpha23, 2026-11-26)

Spike code: branch `spike/rc-json-fragment` (`compat-tests/.../RcJsonFragmentSpikeTest.kt`), run on
the real player under Robolectric, PNGs looked at; the shipped feature (T-049) was then checked on
the emulator (2026-11-26: tiles render as the golden, taps navigate). Sources:
`remote-creation-core/.../creation/json/*`, `remote-core/.../layout/managers/CanvasLayout.java`.

1. **The parser is in the JVM jar** (`remote-creation-core`), but it needs `org.json`, which is not
   on a plain JVM classpath (Android/Robolectric have it; `sdk-server` would need `org.json:json`).
2. **Public `parse(json)` accepts only a whole document**: it wraps the content in
   `mWriter.root {}`. A single component goes through package-private
   `parseComponent(JSONObject)`. A helper in package `androidx.compose.remote.creation.json`
   (split package on the classpath) can call it on **the same `RemoteComposeWriter`** our renderer
   uses, in the middle of an `RcScope` `Column`: the fragment renders between our components and
   its `onClick` → `hostAction("navigate:parcels")` reaches `ComposeCastScreen.onAction` as
   `Action.Navigate("parcels")` (our `ActionCodec` wire form works unchanged).
3. **Extension points are closed**: `registerComponentParser` is public but its `JsonComponentParser`
   interface is package-private + `@RestrictTo` — custom node types also need the split package.
4. **No `image` component** in RC JSON alpha23 (`Unknown component type: image`): bitmaps exist only
   as resources (`defineBitmap(name, obj)` on the parser) drawn by `drawBitmap*` in a canvas.
5. **JSON `canvas` takes only `commands`**: `parseCanvas` ignores `children` (they are silently
   dropped). Components over a drawing = a `box` with a `canvas` (`fillMaxSize`) and siblings on
   top. (The `RcScope` `Canvas` *can* hold children: `CanvasLayout extends BoxLayout`; at API level
   ≥ 8 there is no `CanvasContent` wrapper, children lay out like a box, and all draw operations are
   painted **before** (under) the children — `LayoutComponent` `handleOperations`, then children.)
6. **What worked in a canvas**: `paint.ops` `linearGradient` (with `"width"`/`"height"` ends),
   `shader: 0` to reset, color/style/strokeWidth; `drawRoundRect`, `drawCircle`, `drawPath` with
   SVG path data (`M L Z`; parser also knows `H C S Q A`); infix expressions like `"width - 30"`
   become `ComponentValue` + float expression; `clip: 16` = rounded clip on the box.
7. **`definePattern` (on-device macro with parameters)** works when parsed in the **first pass
   before `root {}`** (spike sets the private `mInFirstPass` by reflection); then
   `{ "type": "<name>", "<param>": "…" }` inflates it anywhere, `"$param"` in the body is replaced.
8. **Modifier order is Compose order**: `[padding, background, clip]` puts padding *outside* the
   background (like `Modifier.padding().background()`), unlike our model's unordered box model
   (ADR 0020).

Verified while building T-049 (alpha23, 2026-11-26; Robolectric + emulator):

9. **Canvas coordinates and stroke widths are pixels**, even with `DOC_DENSITY_BEHAVIOR = DP` (modifier sizes are dp):
   a 48-unit path drew ≈ 48 px. Use the `density` expression: `translate(dx: "width - 64 * density")`
   and `scale(sx: "density", sy: "density")` between `save`/`restore` (all three exist in the JSON
   parser's second command switch, ≈ line 2427, next to `clipRect`).
10. **Path data** (`PathParser.parsePathData`): only `M L H C S Q A a Z` — no `V`, no lowercase
    relative commands except `a`, no `z`; `H` keeps the previous point's y. Anything else throws
    `Unsupported command: X`.
11. **A placeholder that is not a valid value fails the parse, not the layout**: a text sample
    `"Text"` substituted into `drawPath.path` threw `Unsupported command: T` — so every body is
    trial-parsed with sample args, and at render with the real args, on a scratch writer first
    (a parse failing half-way would leave a broken document).
12. **Under Robolectric the RC player has no hit areas before its first draw**: a tap right after
    `setContent` + `waitForIdle` reaches nothing (even a built-in button). Draw a frame first
    (`onRoot().captureToImage()`), as `CustomComponentTapTest` / `AnimatedVisibilityTest` do.
13. `org.json` (needed by the parser) is not on a plain JVM classpath: `sdk-server` depends on
    `org.json:json`.

Verified while building T-057 (alpha23, 2026-11-26; Robolectric, a grid of taps over the component):

14. **`offset` moves the drawing, not the touch area**: a box with `offset {x: 20, y: 108}` and
    `onClick` drew in the right place but answered taps at its un-offset place (the parent's top
    left). Place clickable things with `padding` (layout), never `offset`.
15. **A click covers the component's whole bounds, padding included**, whatever the modifier order
    (`[padding, width, height, onClick]` still answered taps in the padding). For an exact tap area,
    put the padding on an outer box and the `onClick` on an inner box of the wanted size
    (`ComponentDesign.tapArea`).
16. **Themed color IDs via `$colors.<name>`** (verified in `remote-creation-core` alpha23 bytecode,
    2026-11-27): `RemoteComposeJsonParser.parseColor` resolves `"$colors.<name>"` / `"@colors.<name>"`
    from its package-private `mColors` map; `paint.ops.color`, `setColor`, `text.color`, and
    `linearGradient.colors` (via `colorIdMask`) all pass the registered `addThemedColor` ID instead
    of a literal ARGB int, so custom components switch cleanly on `player.setTheme(LIGHT / DARK)`.
17. **A component's decorators are painted under its content** (`LayoutComponent.internalPaintingComponent`,
    `remote-core` alpha23, 2026-12-03): `mComponentModifiers.paint` (background, border, …) runs
    first, then the content (`handleOperations`, children). Border and background are paint-only: no
    layout change. So an `image` or a child with a background that fills the component hides its
    border completely (seen in the admin's selection frame, phone preview). To keep a border visible
    over content, inset the content with padding (sizes include padding: fixed/fill sizes stay put).
18. **Live float variables (`$var`) & `{"value": …, "anim": s}` in RC JSON** (verified alpha25
    bytecode, 2026-12-03): `RemoteComposeJsonParser.mVariables` (package-private) maps variable names
    to NaN-encoded float IDs referenced via `$<name>` in both standalone values and infix expressions
    (`RcJsonBridge.registerFloat`, used to pass `{{values.<name>}}` into custom component `number`
    params). `ExpressionParser.parseExpressionWithAnim` also accepts `{"value": <expr>, "anim": <sec>}`
    as a shorthand for `floatExpression(rpn, anim(sec))`.
19. **`width` modifier in RC JSON = a fixed width in dp** (verified alpha25 sources
    `DefaultModifierParsers` + player, 2026-12-05): `"width": <float>` → `RecordingModifier.width`,
    the same unit as `"height"`. A designed component with `widthMode: wrap` compiles to it instead
    of `fillMaxWidth`; in a screen column it sits at the start, exactly that wide (compat
    `DesignWidthModeTest`, and on the emulator in the Preview app: an 80 dp circle next to a
    full-width card). Canvas expressions using `width` then see the fixed width, so anchors resolve
    to the design positions.

## Live updates (verified alpha23, 2026-11-24, PoC on the emulator)

RC has **data-update documents**: a document whose header has `Header.DOC_DATA_UPDATE = 1`
(`HTag(Header.DOC_DATA_UPDATE, 1)` in `createRcBuffer`). `RemoteComposePlayer.setDocument` routes
it to `updateDocument` → `CoreDocument.applyUpdate(delta)`, which walks the delta and copies every
`TextData`, `BitmapData`, `FloatConstant`, `IntegerConstant`, `LongConstant` and **`DataListFloat`**
into the playing document **by id**; everything else in the delta is ignored. Layout, state, scroll
and running animations stay.

- **Ids are stable** when the server renders the same structure with different values (the writer
  allocates ids sequentially), so a data update = *render the same screen again with the header
  flag*. A structural change (list length, components shown/hidden) changes ids → send a full
  document (`setDocument`) instead.
- Host-side values: `player.setUserLocalFloat/String/Int/Color(name, v)` set `"USER:" + name`
  (declare the variable as `remoteNamedFloat("USER:cpu", …)` in `Global { }`, behavior 18). There is
  **no float-array setter** on the player — series go through data-update documents.
- Measured (PoC: gauge + number + status text + 24-point sparkline, Medium_Phone_API_37 `-gpu
  host`): data-update document ≈ 3.9–4.7 KB; `updateDocument` 3.9 ms average, 12.7 ms max; **10
  updates/s over a WebSocket for 12 s, 119 applied, no skipped frames**. Between updates `anim()`
  expressions animate locally.
- A data-update document is **the whole render** with the header flag: the player reads only its
  data operations, but the bytes are as large as a full document (live demo: ≈ 8.4 KB/frame). It
  keeps state and animations, it does not save bandwidth; a smaller delta (only the data ops) is
  a possible optimization. Structure is compared with `Operation.write(WireBuffer)` of every
  decoded operation (values reduced to type + id), `RemoteComposeRenderer.structure` (T-047).
- Transport is ours (RC has none): the PoC used Ktor `webSocket` (server) and Ktor client with the
  **OkHttp** engine (the `Android` engine has no WebSocket support) →
  [ADR 0029](decisions/0029-live-screens-websocket-data-updates.md).

---

## 3D scenes (verified alpha26, 2026-12-23, T-105)

Read in the published sources (`remote-core` `operations/d3/`, `Paint3DContext`; `remote-player-core`
`JavaPaint3DContext`; `remote-creation-core` `RcScene3DScope.kt`) and run with the real player under Robolectric and
on the emulator. The upstream specification is `remote-core/doc/PROTOCOL_3D.md` on androidx-main. We use it in
`sdk-server` `render/Model3d.kt` ([ADR 0070](decisions/0070-3d-models-from-glb-files.md)).

- **Since alpha25.** The published alpha24 jars have the opcode numbers and none of the classes: an alpha24 player
  refuses the document ("Unknown operation encountered"). Only the experimental profiles allow them; ours (513) does.
- **Triangle meshes, no model files:** there is no glTF or OBJ loader, no vertex colors, skins or animation. A mesh
  is `int` indices, positions, optional normals (without them every triangle is flat) and optional texture
  coordinates, all literal numbers: 32 bytes per vertex with both, 12 per triangle, at most a million of each.
- **Conventions:** right-handed, +Y up, the camera looks along −Z, counter-clockwise triangles face the viewer,
  matrices are column-major, angles are radians. A positive turn around +Y moves the front to the right.
- **Order:** `clearDepth` starts a scene and setting the camera resets the model matrix. Lights gather in the
  `scene3D` block and are written with the next `drawMesh`: call `clearLights()` before another set. Mesh ids are a
  table of their own, apart from variable ids. Transparent meshes (`RcMeshMode.Transparent`) write no depth: draw
  them last.
- **The camera's `aspect`** is a plain `Float` in the DSL, but the player accepts a variable there:
  `(w / h).flush().toFloat()` follows the size on the device.
- **Light:** a set without an ambient light gets 0.2 of white. Ambient light 1.0 alone shows the plain colors. The
  highlight is Blinn-Phong; strength 0 = matte. `color` multiplies the texture.
- **Textures:** one at a time, the nearest pixel, v = 0 is the **bottom** row (glTF counts from the top), nothing
  repeats outside 0..1 (clamped), alpha 0 is a hole. They count in the 20 MB of `MAX_BITMAP_MEMORY`.
- **Data updates** (ADR 0029) cannot change a mesh or a texture; an angle that is a float constant with an id can
  change. Every `remoteFloat(v)` gets an id of its own in alpha26, equal or not (only integers are shared).
- **Drag:** `STOP_GENTLY` and `STOP_NOTCHES_EVEN` run on after a flick in the same way, the second to a whole notch.

**It draws on the CPU, in every frame that repaints the document**, also while the page scrolls and when the model is
scrolled off the screen (only invisible components are skipped). Drawing time per frame on the emulator (arm64 on
Apple silicon, `-gpu host`), a model 1080 px wide and 320 dp high, median while dragging / scrolling; a mid-range
phone is slower (not measured):

| Triangles | Draw time | Document, raw / gzip |
|---|---|---|
| 5,000 | 6.6 / 5.9 ms | 128 / 64 KB |
| 10,000 | 7.8 / 7.2 ms | |
| 15,500 (DamagedHelmet, 1024 px texture) | 11.2 / 11.6 ms | 954 / 580 KB |
| 20,000 | 11.2 / 10.3 ms | 682 / 298 KB (textured) |
| 49,000 | 22.8 / 20.7 ms (39–44 fps) | 1,205 / 602 KB |

A frame has 16.7 ms, so `sdk-server` warns above 20,000 triangles and refuses more than 50,000. A model that turns by
itself hits the player's frame limit (behavior 41).

**The web player** (rc-players 4.21.1, `/play` and the panel's interactive preview, checked in Chromium):

- 3D is an extension: without `?extensions=3d` in the address of its page the document is refused.
- It runs 3D operations only inside a canvas. A mesh defined at document level (`global { scene3D { … } }`), which
  Android accepts, is left out without an error, and nothing is drawn.
- It refuses the **whole document** when a `TouchExpression` outside a scroll stops with `STOP_GENTLY`; notches are
  accepted, but there a drag ends without running on.
- It knows neither ambient light, nor double-sided and transparent meshes (source): it always adds 0.2 of white, so a
  scene lit only by an ambient light is dark there, and a surface has no back.
- The Swift player of the iOS sample has no switch for extensions (source), so it cannot open a screen with a model.

---

## Player (Android)

- `RemoteComposePlayer.setDocument(RemoteDocument)`; decode `RemoteDocument(bytes)` off the main
  thread.
- Emulator performance: start the emulator with `-gpu host` (without it ~20x slower).
- Texts from documents appear in the accessibility tree (useful with `uiautomator dump`).
- Under Robolectric (paused looper) the player's animations (`anim()`, e.g. a `gauge` filling up)
  follow the looper clock: a capture right after `setDocument` shows the first frame;
  `ShadowLooper.idleFor(3 s)` before capturing shows the end state, identical every time
  (alpha23, Robolectric 4.17, 2026-11-24; T-048 `Renderer`).
- **R8 / minify (verified alpha23, 2026-11-28, T-058):** `remote-core`, `remote-player-core` and
  `remote-player-view` ship **no** consumer R8 rules and need none: none of their 831 classes
  references `java/lang/reflect`, `Class.forName` or `ServiceLoader` (scanned the jars/AARs). An
  `app-template` build with `isMinifyEnabled = true` played the demo screens and a live screen on
  the emulator. Re-scan on every RC upgrade.
- **Measured component bounds after layout (verified alpha25, 2026-12-07, T-069):**
  `RemoteComposePlayer.setDocument(RemoteDocument)` lays out the same `CoreDocument` in place.
  Walking `coreDocument.rootLayoutComponent` (skipping `!component.isVisible`) gives every
  `LayoutComponent`'s `CoreSemantics` (`mContentDescriptionId` resolved via
  `coreDocument.remoteComposeState.getFromId(id)`) and its root-pixel bounds via
  `component.getBoundsInSemanticParent(intArray, null)` (accounts for padding and scroll without
  needing a `RemoteContext`). Exposed through `ScreenDocument.layoutNodes()` in `sdk-android`.

---

## Community players

Verified on **2026-12-06** against all **13** built-in demo screens generated by `server-app`
(RC `1.0.0-alpha25`, `HEADER v1.1.0`, `DOC_PROFILES 513`, `DENSITY_BEHAVIOR 2`), rendered at
`412×915` and compared visually against `compat-tests/src/test/screenshots/*.png` (T-067).

**Versions in use (2027-01-02):** `yschimke/rc-players` **5.1.0** in the admin's interactive preview and `/play`
(`RcPlayerAssets.VERSION`, npm `@yschimke/remote-compose-player-cmp`); **4.21.1** (RC `1.0.0-alpha26`) in the iOS sample
(`examples/ios-preview/project.yml`, bare tag `4.21.1` = `cd45493`; the `v4.21.1` tag carries the `v0.0.0`
placeholder XCFramework URL), which needs a Mac to check a newer one.
4.21.1 → 5.1.0: of the npm files only `rcPlayer.wasm` changed, so the script, its options and its messages are the same.
The two breaking changes of 5.0.0 (#1429, #1406) are about creating documents with rc-players' own libraries, which
compose-cast does not use (judged by their titles in the changelog). Both versions played the same bytes of every
`examples/demo` screen and the built-in `live` in headless Chromium: equal pictures at rest, scrolled, after taps and drags
(ten screens also in dark), and equal host actions, apart from the clock, the ticker and live data. Taps a few milliseconds
apart during an animation land differently from run to run, in either version: wait between taps when comparing. 4.21.0 → 4.21.1: of the npm files only `rcPlayer.wasm` changed; all 22 `examples/demo`
screens match 4.21.0 in `/play` (headless Chrome) and in the iOS sample (simulator, light and dark), apart from the
demo's random photos and the hints of text inputs, which iOS draws now. 4.16.0 cannot decode text input (op 60).
The npm package comes about 10 minutes after a release, the bare SwiftPM tag about an hour (`v4.17.0` had neither):
take the newest release that has both.

**Text inputs** (4.21.1, checked in the iOS sample on a simulator 2026-12-23): the Compose player edits them only when
the app asks for it, otherwise they are boxes without hints. Swift: `RemoteComposePlayerController.configureTextInput`
before the document is shown, and `.ignoresSafeArea(.keyboard)` on the player view. It reports the named string
(`input:<name>`) with its start value and then every change. A touch outside the inputs writes the text and closes the
keyboard before the click runs, as on Android. New `data` rebuilds the player, which closes the keyboard and loses a tap
in progress (5 of 16 taps on an input of a live screen), so hold it back while the user types or touches the screen, and
0.5 s longer (then 1 of 76: a tap in the first 30 ms of the new player is still lost). The controller puts the typed text
into the next document that has the same names, so use one controller per screen. The web player's script has an
`editableInputs` option, but with it fields still cannot be edited (4.21.1 and 4.22.0, tried 2026-12-26):
`/play` asks for the text in a dialog and the admin preview only draws the fields.

**`FILL` children in a wrap-width column next to a `weight` sibling** (4.19.0, checked in `/play` 2026-12-22):
the column takes the whole row and the sibling gets no width; the AndroidX player leaves it room. The renderer
therefore wraps the content-sized children of such a column (`childSlot` in `Containers.kt`).

| Player | Repo & commit | Date | Target tested | Result on 13 demo screens |
|---|---|---|---|---|
| **yschimke/rc-players (CMP)** | [yschimke/rc-players](https://github.com/yschimke/rc-players) `92a7cb8` (`v4.6.0`) | 2026-12-06 | JVM Desktop (`renderRcPng`, same CMP code as iOS XCFramework / Wasm) | **13/13 parse & render pixel-faithfully** (images, icons, `ColorTheme`, `CoreText`, `Canvas` gauges/sparklines/SVG/gradients, `FitBox`, `CollapsibleRow`, `Flow`, `StateLayout`, sliders) |
| **rcX (C++ / Skia)** | [camaelon/remotecompose-experiments](https://github.com/camaelon/remotecompose-experiments) `84b4100` (`players/cpp`) | 2026-11-09 | macOS arm64 headless (`rc2image --theme light`) | **13/13 parse**; **9/13 render faithfully**; **4/13 render with missing images** (`LAYOUT_IMAGE` op 234) |
| **jamesgoodwin/remotecompose-ios** | [jamesgoodwin/remotecompose-ios](https://github.com/jamesgoodwin/remotecompose-ios) `016a7d7` | 2026-09-09 | Desktop JVM (`RemoteComposeParser` + `RemoteComposeCanvas`) | **1/13 parses, 0/13 render** — 12/13 fail at byte 87 (`Opcode 97` / older RC alpha wire format); `interactive` parses 209 ops then throws `IllegalStateException` on render |
| **remotecomposeplayer-cmp (KMP / CMP)** | [deanalvero/remotecomposeplayer-cmp](https://github.com/deanalvero/remotecomposeplayer-cmp) `da75737` | 2026-12-04 | Desktop JVM (`RemoteComposeEngine.parseStream`) | **0/13 parse** — fails immediately on `COLOR_THEME` (op 196) and desynchronises stream |
| **deanalvero/RemoteComposeUI** | [deanalvero/RemoteComposeUI](https://github.com/deanalvero/RemoteComposeUI) `231fa0d` | 2026-11-26 | Source inspection (`OperationRegistry.swift`) | Early SwiftUI prototype (**20 opcodes** total; no `ColorTheme`, `CoreText`, `Box`, `Padding`, `Click`, `HostAction`, `Bitmap`/`Image`) |
| **camaelon KMP Desktop** | `camaelon/remotecompose-experiments` `84b4100` (`players/compose`) | 2026-11-09 | Source inspection only | Hardcodes local `/Users/nico/androidx/.../remote-core` path; JVM Desktop only (no iOS) |
| **camaelon TypeScript** | `camaelon/remotecompose-experiments` `84b4100` (`players/typescript`) | 2026-11-09 | Source inspection only (no Node installed) | Implements `COLOR_THEME` (196) and `LAYOUT_IMAGE` (234) in source; web/VS Code target |

### Per-screen compatibility (2026-12-06)

| Screen | Size (B) | Ops | `yschimke/rc-players` (`v4.6.0`, CMP) | `camaelon` C++/Skia (`84b4100`, `--theme light`) | `jamesgoodwin` (`016a7d7`) | `deanalvero` CMP (`da75737`) |
|---|---:|---:|---|---|---|---|
| `actions` | 2,333 | 132 | **Pixel-faithful** | **Faithful** (tap hit verified) | **Fails** (op 97) | **Fails** (op 196) |
| `adaptive` | 2,612 | 151 | **Pixel-faithful** | **Faithful** | **Fails** (op 97) | **Fails** (op 196) |
| `collections` | 19,500 | 481 | **Pixel-faithful** (all 10 gallery images + Flow + grids) | **Diff** — 10 `LAYOUT_IMAGE`s blank | **Fails** (op 97) | **Fails** (op 196) |
| `components` | 14,504 | 164 | **Pixel-faithful** (icon + cropped image + button icon) | **Diff** — 3 `LAYOUT_IMAGE`s blank | **Fails** (op 97) | **Fails** (op 196) |
| `custom` | 5,868 | 325 | **Pixel-faithful** (wraps promo subtitle cleanly) | **Faithful** (minor text truncation) | **Fails** (op 97) | **Fails** (op 196) |
| `dashboard` | 8,980 | 346 | **Pixel-faithful** | **Faithful** (dark & light) | **Fails** (op 97) | **Fails** (op 196) |
| `data` | 1,481 | 83 | **Pixel-faithful** | **Faithful** | **Fails** (op 97) | **Fails** (op 196) |
| `echo` (`?word=hello`) | 1,007 | 55 | **Pixel-faithful** | **Faithful** | **Fails** (op 97) | **Fails** (op 196) |
| `interactive` | 5,255 | 273 | **Pixel-faithful** | **Faithful** | **Fails** (render `IllegalStateException`) | **Fails** (op 196) |
| `layouts` | 14,724 | 178 | **Pixel-faithful** (both card images + rounded clips) | **Diff** — 2 `LAYOUT_IMAGE`s blank | **Fails** (op 97) | **Fails** (op 196) |
| `live` | 8,708 | 329 | **Pixel-faithful** (initial frame) | **Faithful** (initial frame) | **Fails** (op 97) | **Fails** (op 196) |
| `main` | 13,684 | 117 | **Pixel-faithful** (hero image + buttons) | **Diff** — 1 hero `LAYOUT_IMAGE` blank | **Fails** (op 97) | **Fails** (op 196) |
| `onboarding` | 3,110 | 180 | **Pixel-faithful** | **Faithful** (tap expands `StateLayout`) | **Fails** (op 97) | **Fails** (op 196) |

### Unsupported operations & verified gaps (from player sources)

- **`yschimke/rc-players` (`v4.6.0`, `92a7cb8`, KMP/CMP):**
  - **13/13** demo screens load and render pixel-faithfully on Desktop JVM (`renderRcPng`, same CMP code as iOS/Wasm) with zero errors or missing images.
  - **Verified on iOS Simulator (2026-12-06, Xcode 26.6, iPhone 17 Pro / iOS 26.5):** a minimal SwiftUI app (`RemoteComposePlayerView` from `RcComposePlayerSwiftUI` linking the published `v4.6.0` `RcComposePlayer.xcframework`, zero Kotlin toolchain in the iOS project) built cleanly, fetched live `.rc` bytes over HTTP from `server-app`, and rendered `main`, `dashboard`, `custom`, and `interactive` pixel-faithfully on iOS (`Debug` simulator `.app` bundle: 57 MB; `RcComposePlayer.xcframework.zip` download: 239 MB across 3 slices: `ios-arm64` 149 MB, `ios-arm64-simulator` 148 MB, `macos-arm64` 449 MB).
  - SwiftPM note: `v4.6.0` tag's `Package.swift` has a `v0.0.0` placeholder; resolve by the **bare** semantic version tag (`4.6.0`, without `v`) so SwiftPM gets the real XCFramework URL and checksum.
  - Exposes `RcComposePlayer` / `RemoteComposePlayerView` with `theme`, `namedValues` / `RemoteComposePlayerController` (host variables), `onEvent` (host actions), and `customComponents`.
  - Ships as KMP/CMP (`iosArm64`, `iosSimulatorArm64`, `macosArm64`, `wasmJs`, Android, JVM), a versioned **SwiftPM XCFramework**, and a browser **Wasm bundle** (`@yschimke/remote-compose-player-cmp`). Also includes an experimental pure-Swift UIKit renderer and Rust (`gpui`/`rune`) explorations.
  - Not yet tested with compose-cast's WebSocket live data-update stream.
- **`camaelon/remotecompose-experiments` C++/Skia (`84b4100`):**
  - Parses all **58** distinct opcodes emitted across the 13 demo screens (`parse.ok = true`, zero layout overflows, zero zero-size components).
  - Supports `COLOR_THEME` (both dark and light themes; `rc2image` defaults to dark, `--theme light` matches our light goldens), `CoreText` (239), `StateLayout` (217) + `VALUE_INTEGER_CHANGE_ACTION` (212), `FitBoxLayout` (176), `CollapsibleRowLayout` (230), `LAYOUT_FLOW` (240), `Canvas` paths/arcs/gradients, `TouchExpression` (157), and exposes `RemoteContext::hostNamedAction` callback for `HostNamedAction` (210).
  - **Only visual gap found:** `LAYOUT_IMAGE` (op 234, `ImageLayout`) is parsed (`AdvancedOperations.h:2400`) and measured by its width/height modifiers (`LayoutOperations.cpp:247, 783`), **but `paintComponent` has no `case 234:` handler**, so images/icons reserve space and paint blank. (`DATA_BITMAP` op 101 *is* decoded in `SkiaPaintContext::loadBitmap` and works via `DRAW_BITMAP` inside `Canvas`.)
  - Also ships an iOS arm64 static-lib CMake setup (`players/cpp/ios/`) and a SwiftUI Metal-backed `iosViewer` (`players/cpp/apps/iosViewer/`, not built here: no Xcode).
- **`jamesgoodwin/remotecompose-ios` (`016a7d7`, KMP + SwiftPM XCFramework):**
  - Last updated 2026-09-09; wire reader lags `1.0.0-alpha25` (12/13 screens fail at byte 87 on opcode 97; `interactive` parses 209 ops then throws `IllegalStateException` on render).
- **`deanalvero/remotecomposeplayer-cmp` (`da75737`, README targets `1.0.0-alpha20`):**
  - `RcParserRegistry` registers **65** opcodes; unknown opcodes consume 8 arbitrary bytes (`RemoteComposeEngine.kt:18`), desynchronising the byte stream.
  - Missing opcodes used by compose-cast's demo screens: `COLOR_THEME` (196, every screen), `CoreText` (239, every screen — only legacy `LAYOUT_TEXT` 208 is implemented), `ACCESSIBILITY_SEMANTICS` (251), `HostNamedAction` (210 — `RemoteComposePlayer` has no host-action callback at all), `DATA_BITMAP` (101) & `LAYOUT_IMAGE` (234), `LAYOUT_FLOW` (240), `FitBoxLayout` (176), `CollapsibleRowLayout` (230) & `MODIFIER_COLLAPSIBLE_PRIORITY` (235), `ANIMATION_SPEC` (14), `MarqueeModifier` (228), `PATH_DATA` (123) & `DRAW_PATH` (124), `DataListFloat` (147).
  - Server version negotiation (ADR 0021) cannot bridge this: `MIN_API_LEVEL = 8` requires `DOC_DENSITY_BEHAVIOR` and compose-cast relies on `ColorTheme`, `CoreText`, `ImageLayout`, and `HostNamedAction`.

### Kobento (successor of `camaelon/remotecompose-experiments`), reviewed 2026-12-11

[github.com/kobento](https://github.com/kobento) (Apache-2.0, pre-1.0, site `mcp.kobento.dev`,
"not affiliated with Google") is the renamed and split-up version of
`camaelon/remotecompose-experiments` tested above. Its READMEs still link `camaelon/kobento-*`.
Repos: `kobento-libs` (C++ engine `rcX`: Skia / Core Graphics / ThorVG, 3D), `kobento-ts`
(TypeScript engine + web player + VS Code extension), `kobento-tools` (`json2rc`, `rc2image`,
`rc2json`, `rc2layout`, the inspector, conformance vs the Java reference, Lottie/AVD converters),
`kobento-desktop`, `kobento-ios`, `kobento-mcu` (ESP32/STM32/Pi), `kobento-net` (HTTP + mDNS push
to displays) and a hosted MCP server whose source is private (`kobento-mcp`).

**Verified from source only, no render run** (`kobento-libs` `b0513f7` 2026-11-25,
`kobento-ts` `668f21e` 2026-11-26, `kobento-tools` `ae9d4b7` 2026-12-05):

- **C++ engine: the `LAYOUT_IMAGE` (234) gap is still open.** `LayoutImage` is registered and read
  (`Operations.cpp:261`, `AdvancedOperations.h:2397`), but its only other use is the `componentId`
  lookup (`LayoutOperations.cpp:895`). No paint path references it, so the 4/13 result above
  (images paint blank) most likely still holds.
- **TypeScript engine:** `ImageLayout` (234) has a `paintingComponent`
  (`src/core/operations/layout/managers/ImageLayout.ts`). Its `GAPS.md` (unregistered and inert opcodes) is
  partly stale: it lists `ANIMATION_SPEC` (14, which our demo screens emit) as unregistered, but
  `src/core/operations/layout/animation/AnimationSpec.ts` now handles it. Its pointer
  `docs/MISSING_SUPPORT.md` lives in `kobento-libs`. `HOST_ACTION_METADATA` (216) is a parse-only
  stub (`StubOperations.ts`). We haven't rendered our documents with this player, so run the 13
  demo screens through it before relying on it.
- **Host contract (TS):** `createHostApi(player)` → `variables()` (declared names + types),
  `set`, `get`, `onAction` (host named actions), `onChange`. This is the same contract as our
  `ComposeCastHostState` + `onActionValue` (ADR 0042).
- **Headless Java reference:** `conformance/java-layout.sh` lays out any document with androidx
  `remote-core` on the JVM and `MockRemoteContext` (from `remote-creation`'s jvmTest, unpublished).
  Text measures at a fixed 100×10 (simple text) or 30 per char × 40 (complex text), so text sizes
  aren't meaningful there. `layout-specs.mjs` runs androidx's `compose/remote/layout-specs` (189
  specs with device-laid-out trees).

**What we take from it:** ideas, not code or dependencies.
[T-076](tasks/T-076-headless-document-check.md) (headless layout check of our documents with
`remote-core`) and [T-077](tasks/T-077-preview-playground-host-values.md) (host values panel in
the admin preview). Not taken: their players (`yschimke/rc-players` stays the non-Android choice,
ADR 0041), `json2rc` (we use androidx's own JSON parser, ADR 0033), and `kobento-net`/MCU (outside
Android-only scope).

---

## Community projects & experiments

### armcha/remotecompose — Web Editor + JVM Converter + Android Player

<https://github.com/armcha/remotecompose> | Live editor: <https://armcha.github.io/remotecompose/>

Full server-driven UI pipeline outside the Google App Widget path:

```
CREATION (JVM Server)                   PLAYBACK (Android App)
┌────────────────────────┐              ┌────────────────────────┐
│  Web drag-and-drop     │              │  RemoteComposePlayer   │
│  editor (HTML/JS)      │   binary     │  (View-based)          │
│  → JSON config         │──  .rc  ────▶│                        │
│  → RemoteComposeWriter │   files      │  No creation deps!     │
└────────────────────────┘              └────────────────────────┘
```

Key takeaways: creation and playback are fully separable; `RemoteComposeWriter` from
`remote-creation-core` + `remote-creation-jvm` works on pure JVM; `RemoteComposePlayer` is
View-based → wrap in `AndroidView`.

### camaelon/remotecompose-experiments — Multi-platform Players

<https://github.com/camaelon/remotecompose-experiments>

Players for multiple targets: C++/Skia (macOS/iOS/headless), Kotlin Multiplatform (Desktop),
TypeScript (Web/VS Code). The `.rc` binary format is **not Android-only** (verified in T-067 above).

---

## Kotlin Multiplatform (KMP) support

Google/Jetpack has no official KMP support for Remote Compose (Android-only as of 2026-12-06;
[ADR 0022](decisions/0022-android-only.md)).

| Option | Status (verified 2026-12-06, T-067) |
|---|---|
| `yschimke/rc-players` (`v4.6.0`, KMP/CMP + SwiftPM XCFramework + Wasm) | **13/13** compose-cast demo screens render pixel-faithfully; versioned SwiftPM XCFramework + Wasm bundle + `namedValues` / `onEvent` / `customComponents` |
| `camaelon/remotecompose-experiments` C++/Skia (`rcX`) | 13/13 parse, 9/13 render faithfully, 4/13 missing only `LAYOUT_IMAGE` paint; has iOS Metal/SwiftUI viewer |
| `jamesgoodwin/remotecompose-ios` (KMP + SwiftPM XCFramework) | 1/13 parses, 0/13 render (lags `1.0.0-alpha25`, last updated 2026-09-09) |
| `deanalvero/remotecomposeplayer-cmp` (KMP/CMP) | 0/13 compose-cast demo screens parse (missing `COLOR_THEME`, `CoreText`, `HostNamedAction`, `DATA_BITMAP`/`LAYOUT_IMAGE`, etc.) |
| `deanalvero/RemoteComposeUI` (SwiftUI) | Early prototype (20 opcodes in `OperationRegistry.swift`) |

---

## Official sources

| Resource | URL |
|---|---|
| Conceptual guide | <https://developer.android.com/develop/ui/compose/system/remote-compose> |
| AndroidX releases | <https://developer.android.com/jetpack/androidx/releases/compose-remote> |
| Foundation artifacts | <https://developer.android.com/jetpack/androidx/releases/compose-remote-foundation> |
| Wear OS | <https://developer.android.com/jetpack/androidx/releases/wear-compose-remote> |
| Procedural components guide | <https://github.com/androidx/androidx/blob/androidx-main/compose/remote/remote-creation/doc/guides/PROCEDURAL_COMPONENTS_GUIDE.md> |
| AndroidX source | <https://github.com/androidx/androidx/tree/androidx-main/compose/remote> |
