# Android SDK guide

`io.composecast:sdk-android` embeds **server-driven screens** in your own Jetpack Compose app:
the server renders [Remote Compose](../remote-compose.md) documents, the SDK fetches and plays
them natively. You keep your navigation, design system and native screens; compose-cast screens
live inside them (or take over the whole app — your choice).

Three levels, one dependency:

| Level | API | Use when |
|---|---|---|
| 1 — one screen | `ComposeCastView` | A promo, home or info screen inside a native app |
| 2 — a flow | `ComposeCastFlow` + `ComposeCastNavigator` | Several server screens with a back stack, mixed with native screens |
| 3 — full control | `ComposeCastClient` + `ComposeCastScreen` | You fetch, cache and route everything yourself |

A runnable sample of levels 1–2 (with a native screen pushed from a server action and a mixed-app
host bridge tab) is in
[`distribution/android-sdk-sample/`](../../distribution/android-sdk-sample/app/src/main/kotlin/io/composecast/sdksample/MainActivity.kt).
It builds in CI with R8 enabled (`./scripts/verify-sdk-consumer.sh`).

The SDK is **Material-free** (Compose foundation/ui only, [ADR 0035](../decisions/0035-android-sdk-public-api.md)):
it fits Material 2, Material 3 or a custom design system. Loading and error states are composable
slots with minimal defaults.

## Requirements

- Android `minSdk 26` (the Remote Compose player), a Jetpack Compose app.
- A compose-cast server to talk to: [install one](../playbooks/install-server.md) or run the demo
  locally (`./gradlew :server-app:run` → `http://localhost:8080`; from the emulator use
  `http://10.0.2.2:8080`). When one server hosts several apps ([ADR 0062](../decisions/0062-several-apps-per-server.md)),
  include the app's slug in `serverUrl` (e.g. `https://cast.example.com/allegro`); no other SDK
  change is needed.
- Toolchain the sample uses: AGP 9.5.1 (built-in Kotlin — do **not** apply
  `org.jetbrains.kotlin.android`), Kotlin Compose plugin 2.4.21, `compileSdk 37`.

**New app?** Start from the Hello World template instead of these steps: `android-app.zip` of the
[latest release](https://github.com/ljarka/compose-cast/releases/latest) (=
[`distribution/android-app/`](../../distribution/android-app)) already has the dependency, the
client and a `ComposeCastFlow` ([ADR 0058](../decisions/0058-app-template-is-a-plain-android-app.md)).

## 1. Add the dependency

Artifacts are published on the compose-cast Maven repository (Reposilite,
[ADR 0019](../decisions/0019-self-hosted-maven-reposilite.md)). In `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        maven("https://maven.jarka.club/releases")
        google()
        mavenCentral()
    }
}
```

In your app module:

```kotlin
dependencies {
    implementation("io.composecast:sdk-android:<version>")
}
```

`<version>` is your server's release: read `serverVersion` at `https://<your server>/version`
(`{"serverVersion": "0.31.0", …}`). Servers up to 0.30.0 always answer `1.0.0`: use the image tag there. `main` or
`development` means the server does not run a release.

`io.composecast:protocol` comes transitively (`api`): the `Action` types you route are part of the
SDK's public API. No Remote Compose types ever leak into your code — the player is an internal
detail of the SDK ([ADR 0002](../decisions/0002-confine-restricted-remote-compose-api.md)).

## 2. Configure the client

One client per server. `ComposeCastConfig` is a data class — keep it **stable** (a fresh `headers`
lambda on every recomposition would recreate the client):

```kotlin
val config = remember {
    ComposeCastConfig(
        serverUrl = "https://cast.example.com",
        // Called once per request (and per WebSocket connect), so a refreshed token applies
        // to the next request. Reserved protocol headers cannot be overridden here.
        headers = { mapOf("Authorization" to "Bearer ${tokenProvider.current()}") },
        logEnabled = BuildConfig.DEBUG, // HTTP logs to logcat, tag "ComposeCast"
    )
}
val client = rememberComposeCastClient(config)
```

A server locked with a password ([ADR 0069](../decisions/0069-server-password.md)) needs it on every request:
`headers = { mapOf(Headers.PASSWORD to URLEncoder.encode(password, "UTF-8")) }`; without it calls fail with 401.

`rememberComposeCastClient` closes the client when the composition goes away. With DI or several
screens, create one `ComposeCastClient(config)` yourself (it is `Closeable`) and share it — clients
hold a connection pool and an ETag cache.

Config knobs (defaults): `connectTimeoutMs` 10 s, `requestTimeoutMs` 15 s, `socketTimeoutMs` 15 s,
`cacheSize` 32 (ETag revalidation cache; `0` disables), `playerVersion` = the Remote Compose
release the SDK was built with (sent as `X-Composecast-Player-Version`; override only to
impersonate another player in tests).

## Level 1 — one screen: `ComposeCastView`

Fetches a screen by id, shows `loading` while fetching, the screen when ready, `error` with a
retry when it fails. Live screens update themselves (below).

```kotlin
ComposeCastView(
    client = client,
    screenId = "promo",
    modifier = Modifier.fillMaxSize(),
    params = mapOf("id" to "42"),   // GET /screens/promo?id=42
    reloadKey = refreshCounter,     // change it to fetch again
    onAction = { action -> /* host actions; nothing is handled for you at this level */ },
)
```

`modifier.haptic` (T-019) arrives as a `haptic:<kind>` host action that the SDK performs on the
player view itself; it never reaches `onAction`.

- `params` are the server screen's query parameters (data sources bind them).
- Changing `screenId` or `params` fetches the new screen; `reloadKey` refetches the same one.
- `onStateChanged` reports `ComposeCastUiState.Loading / Ready(screen) / Error(error)` — e.g. to
  show `screen.title` in your app bar.
- `loading` / `error` are slots; the defaults are `ComposeCastDefaults.Loading` (spinning arc) and
  `ComposeCastDefaults.Error` (message + Retry), foundation-only. Pass your own to match your app:

```kotlin
ComposeCastView(
    client = client,
    screenId = "promo",
    loading = { CircularProgressIndicator() },
    error = { failure, retry ->
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(ComposeCastDefaults.errorMessage(failure))
            TextButton(onClick = retry) { Text("Try again") }
        }
    },
)
```

## Level 2 — a flow: `ComposeCastFlow` + `ComposeCastNavigator`

Server screens with a **saved back stack** (survives rotation and process death), system Back,
and default action handling:

```kotlin
val navigator = rememberComposeCastNavigator(startScreen = "main")
ComposeCastFlow(
    client = client,
    navigator = navigator,
    modifier = Modifier.fillMaxSize(),
    onAction = { action ->
        // Return true to handle it yourself; false lets the flow handle it.
        action is Action.Track && run { Log.d("MyApp", "track ${action.event} ${action.params}"); true }
    },
)
```

Default handling (when `onAction` returns `false`):

| Action | The flow does |
|---|---|
| `Action.Navigate(screen, params)` | pushes the screen on the back stack |
| `Action.Reload` | fetches the current screen again |
| `Action.OpenUrl(url)` | `onOpenUrl` — by default an `ACTION_VIEW` intent |
| `Action.Track`, `Action.Custom` | nothing — intercept them (analytics, native screens) |
| `Action.Toggle / Show / Hide` | already ran **on the device** inside the document; only reported |

Navigator API (all Compose state, main thread): `navigate(screen, params)` /
`navigate(Action.Navigate)`, `replaceRoot(screen, params)` (e.g. after login, or a new home from
`client.getBrand().homeScreen`), `pop()`, `reload()`, `canGoBack`, `backStack`, `current`.
`rememberComposeCastNavigator(startScreen = null)` starts empty — the flow shows its loading slot
until you `replaceRoot`.

### Toolbar and bottom navigation from the server (T-086)

The server can describe a **native top app bar per screen** (`toolbar`, `bottomBar` in the screen
JSON) and **one bottom navigation bar** for the app (`GET /navigation`); neither is part of the RC
document ([ADR 0061](../decisions/0061-native-app-chrome-toolbar-and-bottom-navigation.md)). The SDK
gives you the data, one back stack per tab and the icon vectors; you draw the bars with your toolkit.
With Material 3:

```kotlin
val tabs = rememberComposeCastTabs(client, fallbackScreen = "main") // GET /navigation, saved stacks
var shown by remember { mutableStateOf<ScreenDocument?>(null) }
val chrome = shown?.chrome ?: ScreenChrome.DEFAULT
val openUrl = ComposeCastDefaults.openUrl(LocalContext.current)
BackHandler(enabled = !tabs.navigator.canGoBack && tabs.selectedId != tabs.items.firstOrNull()?.id) {
    tabs.backToFirstTab()
}
Scaffold(
    topBar = {
        if (!chrome.toolbar.hidden) TopAppBar(
            title = { Text(shown?.title.orEmpty()) },
            navigationIcon = {
                if (tabs.navigator.canGoBack && chrome.toolbar.navigation != ToolbarNavigation.None) {
                    IconButton(onClick = { tabs.navigator.pop() }) {
                        val close = chrome.toolbar.navigation == ToolbarNavigation.Close
                        Icon(ComposeCastIcons.vector(if (close) "close" else "arrow_back")!!, "Back")
                    }
                }
            },
            actions = {
                chrome.toolbar.actions.forEach { item ->
                    IconButton(onClick = { if (!tabs.navigator.perform(item.action, openUrl)) handle(item.action) }) {
                        ComposeCastIcons.vector(item.icon)?.let { Icon(it, item.label) } ?: Text(item.label)
                    }
                }
            },
        )
    },
    bottomBar = {
        if (tabs.items.isNotEmpty() && chrome.bottomBar) NavigationBar {
            tabs.items.forEach { item ->
                NavigationBarItem(
                    selected = item.id == tabs.selectedId,
                    onClick = { tabs.select(item.id) }, // again = back to the tab's first screen
                    icon = { ComposeCastIcons.vector(item.icon)?.let { Icon(it, null) } },
                    label = { Text(item.label) },
                )
            }
        }
    },
) { padding ->
    key(tabs.selectedId) { // one flow per tab: its own back stack
        ComposeCastFlow(
            client = client,
            navigator = tabs.navigator,
            modifier = Modifier.padding(padding).fillMaxSize(),
            onStateChanged = { if (it is ComposeCastUiState.Ready) shown = it.screen },
        )
    }
}
```

- `ScreenDocument.chrome` comes with the screen (a header, cached with the document); a screen without
  `toolbar` has the default: its title and an arrow back when possible.
- `rememberComposeCastTabs` shows the fallback screen alone when the server has no navigation (or is
  older than 0.19, or unreachable), so the same code works without a bar. `tabs.update(navigation)`
  applies a navigation you load yourself.
- `ComposeCastNavigator.perform(action, onOpenUrl)` does what the flow does with a screen's action
  (`navigate`, `reload`, `open_url`); `false` = yours to handle (`event`, `track`, `custom`).
- `ComposeCastIcons.vector(name)` maps the [icon catalog](../screen-json-format.md#toolbar-and-bottom-bar-native-app-chrome-t-086-adr-0061)
  to bundled vectors (no download); `null` for a name newer than your SDK: show the label.

### Bridging to native screens

`onAction` sees every action **first**. Open your own Compose screen and return `true`. Keep the
flow **composed underneath** an overlay — replacing it would discard its back stack, scroll and
player state (hoist the navigator for the same reason):

```kotlin
val navigator = rememberComposeCastNavigator(startScreen = "main") // app level, stable
var nativeScreen by rememberSaveable { mutableStateOf<String?>(null) }
// …
Box(Modifier.fillMaxSize()) {
    ComposeCastFlow(
        client = client,
        navigator = navigator,
        onAction = { action ->
            when {
                action is Action.Custom && action.payload == "openProfile" -> {
                    nativeScreen = "profile"; true
                }
                else -> false
            }
        },
    )
    if (nativeScreen != null) {
        BackHandler { nativeScreen = null } // system Back closes the overlay first
        ProfileScreen(onBack = { nativeScreen = null }) // your composable, opaque background
    }
}
```

The server author decides which buttons emit `custom:<payload>` (screen JSON / admin panel);
your app decides what they mean. The sample app does exactly this with the demo `actions` screen.

## Level 3 — full control: `ComposeCastClient` + `ComposeCastScreen`

Fetch yourself, play a `ScreenDocument` anywhere:

```kotlin
val client = remember { ComposeCastClient(ComposeCastConfig(serverUrl = "https://cast.example.com")) }
DisposableEffect(client) { onDispose { client.close() } }

var screen by remember { mutableStateOf<ScreenDocument?>(null) }
var error by remember { mutableStateOf<ComposeCastError?>(null) }
LaunchedEffect(Unit) {
    screen = try {
        client.getScreen("main")            // suspend; params: getScreen("movie", mapOf("id" to "42"))
    } catch (e: CancellationException) {
        throw e                             // cancellation is not an error — rethrow
    } catch (e: Exception) {
        error = e.toComposeCastError(); null
    }
}
// show `error` with your own UI or ComposeCastDefaults.Error (see Errors and retry below)

screen?.let {
    ComposeCastScreen(screen = it, modifier = Modifier.fillMaxSize()) { action ->
        when (action) {
            is Action.Navigate -> { /* push it your way */ }
            is Action.OpenUrl -> { /* open it your way */ }
            else -> { }
        }
    }
}
```

Client API: `getScreen(id, params)` (ETag revalidation built in), `listScreens()`,
`getBrand()` (colors + `homeScreen`), `liveScreen(id, params): Flow<ScreenDocument>`.
`ScreenDocument`: `id`, `title`, `sizeBytes`, `liveEveryMs` (null = not live), `layoutNodes()`
(measured semantic bounds, for tooling). `ScreenDocument.fromBytes(id, title, bytes)` plays
documents you obtained yourself.

## Mixed apps (native ↔ screen bridge)

When a server-driven screen lives inside a native app that owns its own state (cart count, signed-in
user, toggles), both directions work **without refetching the document** ([ADR 0042](../decisions/0042-mixed-apps-host-variables-and-events.md)):

```
Native app                                      Server-driven screen
──────────                                      ────────────────────
ComposeCastView / Flow / Screen                 "host": { "cartCount": { "type": "float", "default": "0" } }
  hostState["cartCount"] = 3   ── in place ──▶  {{host.cartCount | round}}  (no HTTP request)
  onActionValue = { a, v -> }  ◀── on tap ────  Action.Event("openCart", args, value = "{{host.cartCount}}")
```

1. **Declare host variables on the server** (screen JSON or Kotlin DSL):

```json
{
  "id": "host",
  "title": "Mixed app bridge",
  "host": {
    "cartCount": { "type": "float", "default": "0" },
    "userName": { "default": "Guest" }
  },
  "components": [
    { "type": "text", "text": "Hello, {{host.userName}}", "style": "h2" },
    { "type": "text", "text": "Cart: {{host.cartCount | round}} items" },
    {
      "type": "button",
      "label": "Open native cart",
      "action": {
        "type": "event",
        "name": "openCart",
        "args": { "from": "host" },
        "value": "{{host.cartCount}}"
      }
    }
  ]
}
```

2. **Pass `ComposeCastHostState` and `onActionValue` in Android**:

```kotlin
val hostState = rememberComposeCastHostState() // survives rotation
hostState["cartCount"] = cartCount             // Int or Float for float-typed host vars
hostState["userName"] = userName               // String for text-typed host vars

ComposeCastView(
    client = client,
    screenId = "host",
    modifier = Modifier.fillMaxSize(),
    hostState = hostState,
    onActionValue = { action, value ->
        if (action is Action.Event && action.name == "openCart") {
            openNativeCart(from = action.args["from"], count = value as? Float)
        }
    },
)
```

- **Native → document**: changing a key in `hostState` updates the shown document in place — no
  network call, scroll position and animations stay. Values set before the document finishes loading
  apply automatically once it is shown; unknown variable names are ignored.
- **Document → native**: `Action.Event(name, args, value)` is delivered to `onAction` (for backward
  compatibility) and to `onActionValue(action, value)` with the evaluated on-device value
  (`Int`/`Long`/`Float`/`String`/`FloatArray`, or `null` when `value` is omitted).
- **Native view inside a document** (e.g. a map or video player embedded inside a server layout) is
  separate and tracked in [T-021](../tasks/T-021-native-components.md).

See the **Mixed** tab of [`distribution/android-sdk-sample/`](../../distribution/android-sdk-sample/app/src/main/kotlin/io/composecast/sdksample/MainActivity.kt)
and the demo `host` screen (`examples/demo/screens/host.json`) for a complete runnable example.

## Lists of on-device data (host lists)

When the items live **only on the phone** (contacts in your Room database, local files), the
server can still own the list's layout while no item ever leaves the device
([ADR 0057](../decisions/0057-host-lists-for-on-device-data.md)). The screen declares a host list
and repeats over it:

```json
{ "id": "contacts",
  "plurals": { "contacts": { "language": "en", "one": "contact", "other": "contacts" } },
  "host": { "contacts": { "type": "list", "fields": ["name", "phone", "city"], "size": 200 } },
  "components": [
    { "type": "text", "style": "h2",
      "text": "{{host.contacts__count | round}} {{host.contacts__count | plural:contacts}}" },
    { "type": "repeat", "items": "host.contacts", "as": "c",
      "empty": [ { "type": "text", "text": "No contacts yet" } ],
      "template": [
        { "type": "card",
          "modifier": { "action": { "type": "event", "name": "openContact", "args": { "i": "{{$index}}" } } },
          "children": [
            { "type": "text", "text": "{{c.name}}" },
            { "type": "text", "text": "{{c.phone}} · {{c.city}}", "style": "caption" } ] } ] } ] }
```

The app fills it from its own data and handles the row taps:

```kotlin
val host = rememberComposeCastHostState()
val contacts by dao.all().collectAsState(initial = emptyList())   // your database
LaunchedEffect(contacts) {
    host.setList("contacts", contacts.take(200).map { mapOf("name" to it.name, "phone" to it.phone, "city" to it.city) })
}
ComposeCastFlow(client = client, navigator = navigator, hostState = host, onAction = { action ->
    if (action is Action.Event && action.name == "openContact") {
        val contact = contacts[action.args.getValue("i").toInt()]   // the row index, never the data
        host["detail_name"] = contact.name
        navigator.navigate("contact-detail")
        true
    } else false
})
```

- The document has `size` rows (at most 200: RC has no lazy list, and more rows scroll with jank).
  `setList` fills rows `0..items.size-1` and hides the rest in place. For more items, page or filter
  in the app and call `setList` with the next slice; nothing is fetched again.
- Row values are only on the device, so a list field cannot take filters or appear in an action:
  pass `{{$index}}` and look the item up in your data.
- Forms work the same way. A `textField` value reaches you as `Action.Event` args bound to
  `{{inputs.<name>}}`. Show errors through host variables (`{{host.err_phone}}` under the field).
  **Let the server send the rules with the event**, so the app validates generically and a new
  country or changed rule needs no app release. The sample's convention is `"rule.<field>"`: a
  regex the trimmed value must match whole (keep to syntax that Java and Android's ICU both accept),
  and `"error.<field>"`: the message. These are static strings from the screen, not user data:

  ```kotlin
  val errors = FormRules.validate(action.args)                   // sample: AddressBook.kt
  FormRules.fields(action.args).forEach { host["err_$it"] = errors[it].orEmpty() }
  if (errors.isEmpty()) dao.insert(/* from action.args */)
  ``` A field and its visible label need different accessibility
  texts (e.g. `"Phone field"`), or screen readers and UI tests find the label instead of the input.

The **Contacts** tab of the sample is a complete address book: a list of local contacts,
shipping-address forms for Poland, France and the Netherlands (street, house number, apartment or
addition, postal code and city; each country's rules come from its server screen), and a detail
screen with the shipping label. Its Maestro flow is `distribution/android-sdk-sample/maestro/address-book.yaml`.

## Live screens

A screen the server marks `live` pushes updates over a WebSocket. **Levels 1–2 connect
automatically** while the screen is shown and the app is at least started (the socket closes in
the background and reopens on return, reconnect backoff 1–30 s). Data updates replace values in
place — scroll, state and animations stay ([ADR 0029](../decisions/0029-live-screens-websocket-data-updates.md)).

At level 3, pass the flow to the player yourself:

```kotlin
ComposeCastScreen(
    screen = screen,
    live = client.liveScreen("dashboard"),  // collected only while the app is started
    modifier = Modifier.fillMaxSize(),
)
```

## Dark mode

`darkTheme` (default `isSystemInDarkTheme()`) on `ComposeCastView`, `ComposeCastFlow` and
`ComposeCastScreen` picks the document's themed colors (the server's brand defines light/dark
pairs) and the default slots' colors. Your own chrome follows your own theme — nothing to sync.

## Errors and retry

Failures are typed, no Ktor/exception types in your API:

```kotlin
when (val error = throwable.toComposeCastError()) {
    is ComposeCastError.UpgradeRequired -> // 426: the app's player is too old → ask for an update
        showUpdateDialog(error.minApiLevel)
    is ComposeCastError.Http ->            // the server answered non-2xx (404 unknown screen, …)
        showMessage("Server error ${error.statusCode}")
    is ComposeCastError.Network ->         // not reached: offline, DNS, timeout, TLS
        showMessage("Cannot reach the server")
}
```

`ComposeCastDefaults.errorMessage(error)` gives a ready English message. In levels 1–2 the error
slot receives the same `ComposeCastError` plus a `retry` callback. Rethrow
`CancellationException` — it means another screen was requested, not a failure.

## R8 / minification

The SDK ships consumer rules (packaged as the AAR's `proguard.txt`): your app needs **no extra
rules** for compose-cast. `isMinifyEnabled = true` is verified on every CI run by
`./scripts/verify-sdk-consumer.sh`, which builds the sample's release APK with R8.

## Version compatibility

Every request carries the player's Remote Compose API level and profiles
(`X-Composecast-Rc-Api-Level`, `-Rc-Profiles`). The server renders for the client's level or
answers **426 Upgrade Required** when the screen needs a newer player
([ADR 0021](../decisions/0021-version-negotiation.md)) — surfaced as
`ComposeCastError.UpgradeRequired`. Ship app updates through your usual store flow; screens that
only use older operations keep working on installed apps.

Requests also carry `X-Composecast-Player-Version` — the RC release the SDK was built with
(T-072), because the API level alone cannot tell alpha23 from alpha25. A screen with a `textField` or a
`model3d` needs alpha25; an app with an older player gets the same **426** for it
([ADR 0056](../decisions/0056-text-input-and-rc-version-gate.md)).

## Run the sample

```bash
# emulator running + demo server on the host (./gradlew :server-app:run)
./scripts/verify-sdk-consumer.sh --install   # builds debug + release (R8), installs debug
```

Or open `distribution/android-sdk-sample/` in Android Studio. The sample talks to
`http://10.0.2.2:8080` in debug (cleartext allowed there only); point `SERVER_URL` in
`app/build.gradle.kts` at your server, or build with `-PsampleServerUrl=http://10.0.2.2:8081`.

## Where to go next

- [Screen JSON format](../screen-json-format.md) — what the server can render.
- [Admin panel](../admin-editor.md) — author screens without code.
- Zero-code alternatives: the [Preview app](../../README.md) and branded apps from
  [`distribution/android-app-no-code/`](../../distribution/android-app-no-code/compose-cast.properties) (no Kotlin at all).
