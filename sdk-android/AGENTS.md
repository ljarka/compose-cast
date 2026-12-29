# sdk-android — AGENTS.md

Android SDK for compose-cast. Downloads Remote Compose documents and plays them with the
AndroidX Remote Compose player (`remote-player-view`).

## Public API

| Class | Purpose |
|---|---|
| `ComposeCastConfig` | Server URL, player version (default = the built-with RC version, T-072), logging flag, timeouts, `headers` (suspend provider, e.g. `Authorization`; called per request, reserved protocol names ignored), `cacheSize` (ETag LRU, `>= 0`), `clientImages` (default `true`: `X-Composecast-Client-Images: 1` → Coil loads `USER:image:` bitmaps sized to the device screen, ADR 0049) (T-058) |
| `ComposeCastClient` | `Closeable` Ktor client: `getScreen(id, params)` (→ `ScreenDocument`, ETag revalidation), `listScreens`, `getBrand` (all throw `ComposeCastHttpException` / `ComposeCastUpgradeRequiredException` for non-2xx, T-058); `liveScreen(id, params)`: `Flow<ScreenDocument>` of a live screen's pushes over a WebSocket (T-047) |
| `rememberComposeCastClient(config)` | Composable: a client per composition, closed on dispose / config change (T-058). Several screens or DI: one client per server instead |
| `ComposeCastError` + `Throwable.toComposeCastError()` | `UpgradeRequired(minApiLevel)`, `Http(statusCode)`, `Network(cause)` — classify failures without exception types (T-058) |
| `ScreenDocument` | Decoded RC document + `id`, `title` (from `X-Composecast-Screen-Title`), `sizeBytes`, `liveEveryMs` (from `X-Composecast-Live`; null = not live), `layoutNodes()` (measured bounds of visible semantic nodes after layout, T-069); `fromBytes(..., clock)` accepts an optional `java.time.Clock` for deterministic time-dependent tests/screenshots (T-020) |
| `LayoutNodeBounds` | Measured bounds (`contentDescription`, `left`, `top`, `right`, `bottom` in root pixels) returned by `ScreenDocument.layoutNodes()` for tooling (`preview-renderer`, T-069) |
| `ComposeCastView` + `ComposeCastUiState` | Composable: one screen by id + params, fetched and played; `loading` / `error(ComposeCastError, retry)` slots, `reloadKey`, `onStateChanged` (`Loading` / `Ready(screen)` / `Error`), live screens connected automatically (T-059) |
| `ComposeCastNavigator` + `rememberComposeCastNavigator` | Back stack of `Action.Navigate` entries (Compose state): `navigate`, `replaceRoot`, `pop`, `reload`; saved via `ActionCodec` strings (rotation, process death) (T-059) |
| `ComposeCastTabs` + `rememberComposeCastTabs`, `ComposeCastIcons` | T-086 ([ADR 0061](../docs/decisions/0061-native-app-chrome-toolbar-and-bottom-navigation.md)): bottom navigation state (one saved back stack per tab, fallback screen without items), `ComposeCastNavigator.perform` (the flow's action handling, for toolbar clicks), catalog icons as bundled vectors (`material-icons-core`, the one Material artifact R13 allows); `ScreenDocument.chrome`, `ComposeCastClient.getNavigation()`; `ChromeIconsSvgTest` (T-088) writes/checks the vectors as SVG paths in `server-admin/src/main/resources/chrome-icons.json` for the admin phone frame (`RECORD_CHROME_ICONS=1`) |
| `ComposeCastFlow` | Composable: the navigator's current screen in a `ComposeCastView`; `onAction` sees every action first (`true` = handled), default `Navigate` → push, `Reload` → reload, `OpenUrl` → `onOpenUrl` (default `ACTION_VIEW`); system Back pops (T-059) |
| `ComposeCastDefaults` | Default `Loading` (spinning arc) and `Error` (message + Retry) slots and `errorMessage()`, foundation only (T-059) |
| `ComposeCastScreen` | Composable: `AndroidView` hosting `RemoteComposePlayer`; `live: Flow<ScreenDocument>?` (applies data updates in place, full documents replace the screen; collected only while the app is started); `onAction(Action)`, `hostState`, `onActionValue` (T-068) |
| `ComposeCastHostState` + `rememberComposeCastHostState` | Host-app-owned values (`Int`/`Float`/`String`) applied to the shown document in place without refetching; `Saver` survives rotation (T-068, ADR 0042); `setList(name, items)` fills a host list's cells + count in one snapshot (T-085, ADR 0057) |

## Usage (T-059, recommended)

```kotlin
val client = rememberComposeCastClient(remember { ComposeCastConfig(serverUrl = "https://cast.example.com") })
val navigator = rememberComposeCastNavigator(startScreen = "main")
ComposeCastFlow(client, navigator, Modifier.fillMaxSize(), onAction = { action ->
    action is Action.Custom && openNativeScreen(action.payload) // true = handled here
})
// single screen: ComposeCastView(client, "promo", params = mapOf("id" to "42"))
// low level: ComposeCastScreen(screen = client.getScreen("main"), onAction = { ... }) — see docs/guides/android-sdk.md
```

## Action Routing

Buttons emit RC host actions encoded by `protocol`'s `ActionCodec` (grammar in
`protocol/AGENTS.md`). `ComposeCastScreen` decodes them into typed `Action`s; unknown or malformed
names are logged (`Log.w`, tag `ComposeCast`) and ignored. `protocol` is an `api` dependency because
`Action` is part of this module's public API.

- `haptic:<kind>` host actions (T-019, ADR 0055) never reach `onAction`: `HostActions.kt`
  (`routeHostAction`, `hapticConstant`) performs them on the player view; unknown kinds are ignored
  silently. `resolveActionInputs` substitutes `{{inputs.<name>}}` from `getNamedString("input:<name>")`
  before delivering actions (T-021, ADR 0056; `HostActionsTest`).
- Regexes in code that runs on the device must escape `}` and `]` even where the JVM accepts them
  bare: Android's ICU regex engine rejects `\s*}}` (`PatternSyntaxException` →
  `ExceptionInInitializerError`), and Robolectric uses the JVM's engine, so no unit test notices. The
  unescaped `INPUT_PLACEHOLDER` made every action of every screen disable the player on a device
  (fixed 2026-12-19).

## Logging

`ComposeCastConfig(logEnabled = true)` logs HTTP requests to logcat, tag `ComposeCast`
(`adb logcat -s ComposeCast`). Ktor's default logger needs SLF4J, which Android lacks — the client
installs an `android.util.Log` logger. Debuggable apps also log every routed host action
(`Action: <name>`) and haptic (`Haptic: <kind>`) at debug level (T-019: how the emulator check
sees long-press / double-tap reach the action router).

## Decisions

- **Touch-started animations (2026-12-18, [ADR 0053](../docs/decisions/0053-sdk-refreshes-the-player-clock-on-touch-down.md)):**
  `ComposeCastScreen` plays in `FreshClockPlayer` (internal `RemoteComposePlayer` subclass), which on
  touch down sets the player's stale frame clock (`mFrameTimeNanos`, `mStart`, by reflection, kept in
  `consumer-rules.pro`) to now, so press feedback and quick-tap animations play instead of jumping
  (remote-compose.md behavior 33c). Off under Robolectric. Re-check on every RC upgrade.
- **Tilt (T-107, [ADR 0072](../docs/decisions/0072-tilt-follows-the-phone.md)):** `TiltSensor.kt`, owned by that player; `update(false)` resets `hasValue` so returning from background does not flash stale orientation.
- **Particles (T-108):** that player sets `MotionNames.MOTION` to 0 when animations are turned off, and re-syncs it in `onVisibilityAggregated(true)`.

- **Explicit API (T-055):** `kotlin { explicitApi() }` — every non-private declaration states
  `public` or `internal`. New helpers default to `internal`; `public` is a published-API decision.
  Audited in T-058: every public declaration here is SDK surface, documented with KDoc.
- **High-level composables (T-059, [ADR 0035](../docs/decisions/0035-android-sdk-public-api.md)):**
  the back stack entry **is** `Action.Navigate` (no separate entry type): a button's action is pushed
  as is and saved via `ActionCodec`. `ComposeCastFlow` keys each back stack position, so pushing the
  same screen again starts fresh. `ComposeCastView` connects `liveScreen` only when the shown
  document's id equals the requested one (right after navigating, the previous document is still
  shown for a frame). Cancellation (another screen requested) is never reported as an error.
  `BackHandler` comes from `activity-compose`. **No Material** (rule R13 in
  `scripts/check-architecture.sh`): defaults use foundation/ui only.
- **Custom headers (T-058):** `ComposeCastConfig.headers` is a `suspend` provider evaluated per
  request (per WebSocket connection for `liveScreen`), so a refreshed token applies to the next
  request/reconnect. `X-Composecast-Player-Version`, `-Rc-Api-Level`, `-Rc-Profiles` and
  `If-None-Match` are set by the SDK; entries with those names (any case) are dropped, never sent twice.
- **Player version header (T-072):** `playerVersion` defaults to `RcPlayerVersion.VALUE` =
  `BuildConfig.RC_VERSION`, generated from the catalog (same source as sdk-server's
  `rc-version.properties`; a compile-time constant, so it survives R8 inlining in consumer apps).
  The server ignores it today; per-version gating of post-alpha23 operations is T-021's ADR
  (API level 8 alone cannot tell alpha23 from alpha25 players).
- **R8 (T-058):** `consumer-rules.pro` (packaged as the AAR's `proguard.txt`) keeps the `protocol`
  serializers that Ktor's `body<T>()` looks up by reflection. RC alpha23 needs no rules (no
  reflection, see `docs/remote-compose.md`). Verified: `app-template` built with `isMinifyEnabled`
  passed `smoke.yaml` and `live.yaml` on the emulator.
- **Live screens (T-047, [ADR 0029](../docs/decisions/0029-live-screens-websocket-data-updates.md)):**
  `ComposeCastClient` uses a single Ktor client on the **OkHttp** engine (T-052) for both REST
  (with configurable connect/request/socket timeouts) and WebSockets (`liveScreen`); same version
  headers as GET; reconnects with backoff 1 s … 30 s;
  stops when the server closes with `CANNOT_ACCEPT` (not live / unknown). `ComposeCastScreen`
  sends data-update frames to `updateDocument`, skips a full frame equal to the shown document
  (`contentHash`) and re-registers action callbacks for other full frames; `repeatOnLifecycle(STARTED)`
  closes the socket in the background. The effect is keyed by the player **value**, not the state:
  reading the state inside the effect connected twice (the factory sets it before the first
  effect runs). Verified on the emulator: one connection per visit, 62 frames/min, Home/Back close.

- Player: `remote-player-view` wrapped in our own `AndroidView` (~30 lines), not
  `remote-player-compose` (pulls Compose 1.11 + appcompat; possible since AGP 9.5, revisit with
  the Compose upgrade).
- AGP 9 built-in Kotlin: no `org.jetbrains.kotlin.android` plugin; `jvmTarget` = `targetCompatibility`.
- RC player API is `@RestrictTo(LIBRARY_GROUP)` (alpha20–alpha23); keep it inside this module ([ADR 0002](../docs/decisions/0002-confine-restricted-remote-compose-api.md)).
- Document decoding (`RemoteDocument(bytes)`) runs on `Dispatchers.Default`, not the main thread.
- gzip (T-102): OkHttp asks for it and decodes it by itself, so never set `Accept-Encoding` (that turns its decoding off).
- ETag cache (T-003): last document per (screen, params) in memory, LRU 32; requests carry
  `If-None-Match`; on `304` the cached **bytes** are decoded into a new `ScreenDocument` (a played
  RC document keeps runtime state, so instances are never reused). Disk cache: Etap 7.
- `expectSuccess = true` (per request `false` in `getScreen`, where 304 is expected); `getScreen` turns a non-2xx answer into `ComposeCastHttpException(status)`
  (e.g. 404 unknown screen) so apps can tell "server answered" from "server not reached"
  (any other exception) without depending on Ktor types (Ktor is `implementation`).
- Images are embedded by the server; the player never fetches URLs.
- `minSdk = 26` (required by `remote-player-*`).

## Publishing (T-024)

Published as `io.composecast:sdk-android:<version>` (`maven-publish`; repository setup in the root
`build.gradle.kts`: dry run into `build/maven-dry-run`, Reposilite in the release workflow). Its
public API is used by published apps: a breaking change needs a new compose-cast version.

## Tests (T-050)

`ComposeCastClientTest` runs on the JVM with `ktor-client-mock` (via internal constructor) and covers
200/304 ETag caching, LRU eviction, `cacheSize` 0 / negative, 426 Upgrade Required, HTTP errors,
`listScreens`, `getBrand`, custom headers vs. reserved ones, `Closeable` and the `ComposeCastError`
mapping. `liveScreen` headers are tested against a real Ktor Netty server on a random port with the
real OkHttp engine (`MockEngine` has no WebSocket support).
`ComposeCastNavigatorTest` covers push/pop/replaceRoot/reload and the saver round trip; `ComposeCastHostStateTest` covers host values, `setList` and saver round trip; `TiltSensorTest` covers sensor visibility lifecycle and stale-orientation reset. The
composables are tested end to end in `compat-tests` (`ComposeCastFlowTest`: real server, RC player).
Run via `./gradlew :sdk-android:testDebugUnitTest` (included in `./scripts/verify.sh`).

## External consumer (T-061)

The public API is proven from outside the repo: `distribution/android-sdk-sample/` is a plain
Android app (no `io.composecast.app`, no `app-shell`) depending on the published
`io.composecast:sdk-android`. `./scripts/verify-sdk-consumer.sh` (part of `verify.sh`) publishes to
`build/maven-dry-run` and builds it debug + **release with R8** (`--install` puts the debug APK on
the emulator). Developer guide: `docs/guides/android-sdk.md` (3 levels, headers/auth, live, dark
mode, errors, R8, version negotiation). A breaking change here breaks that build — treat the
sample as a consumer test.
