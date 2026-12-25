# compose-cast

[![CI](https://github.com/ljarka/compose-cast/actions/workflows/ci.yml/badge.svg)](https://github.com/ljarka/compose-cast/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/ljarka/compose-cast)](https://github.com/ljarka/compose-cast/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/ljarka/compose-cast/total)](https://github.com/ljarka/compose-cast/releases)
[![Lines of code](https://img.shields.io/endpoint?url=https://raw.githubusercontent.com/ljarka/compose-cast/badges/loc.json)](.github/workflows/badges.yml)
[![Remote Compose](https://img.shields.io/badge/Remote%20Compose-1.0.0--alpha26-4285F4)](https://developer.android.com/jetpack/androidx/releases/compose-remote)
[![Platform](https://img.shields.io/badge/platform-Android-3DDC84)](docs/decisions/0022-android-only.md)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE)

**compose-cast** is an open-source server-driven UI framework for Android built on top of
[Remote Compose](https://developer.android.com/jetpack/compose/remote-compose) (AndroidX).

Screens are defined in a Kotlin DSL on the server, rendered to Remote Compose binary documents
and played natively on Android by the Remote Compose player — no app update needed to change a
screen.

> **Status: experimental.** Built on `androidx.compose.remote` **1.0.0-alpha26**, whose creation
> and player APIs are marked `@RestrictTo(LIBRARY_GROUP)` and may change between alphas. The
> whole project depends on that API staying usable; see the risk note in
> [ADR 0002](docs/decisions/0002-confine-restricted-remote-compose-api.md).

## Vision

**A showcase of AndroidX Remote Compose with the documents produced on a server:** every RC capability it uses is
demonstrated in the demo app, screenshot-tested, and its verified behavior written down in
[docs/remote-compose.md](docs/remote-compose.md). Any server also plays its app in a browser at `/play`, on a community
player ([ADR 0066](docs/decisions/0066-public-play-page.md)).

It is also a working product, **self-hosted server-driven UI for Android developers**: screens are defined on your own
server (Kotlin DSL, JSON files or the web admin panel your team uses as a CMS), bound to any HTTP API there, and played
natively in your app through `sdk-android`, with no release to change a screen. **Android only**, open source, one server =
one team with one or more apps.

Mission, audience, principles and non-goals: **[specs/mission.md](specs/mission.md)** · how it is
built: [specs/tech-stack.md](specs/tech-stack.md) · what comes next: [specs/roadmap.md](specs/roadmap.md).

### DivKit concepts → Remote Compose → compose-cast

| DivKit concept | Remote Compose primitive (alpha) | compose-cast |
|---|---|---|
| Element tree (containers, text, image) | `Column`/`Row`/`Box`/`Flow`, `Text`, `Image`, `Canvas` | Text, Image, Button, Icon, Divider, Card, Column/Row/Box, Flow, grids, galleries + modifiers ✅; Canvas: `gauge`, `sparkline`, `kpi` ✅; 3D models (`.glb`) ✅; charts ⏳ |
| Templates | Server-side Kotlin functions; RC macros (`defineMacro`/`inflate`) | Whole-app templates in the admin (News, Shop, Events, Weather, Blank) ✅; component templates ⏳ |
| Variables & expressions | Named variables, on-device float/text expressions | Used internally for dp/sp; DSL ⏳ |
| States | `StateLayout` + local value-change actions | `expandable` ✅; general states & tabs ⏳ |
| Actions | Host actions (named) + local value changes | Typed `Action` (navigate with params, open_url, reload, track, custom) ✅ |
| Light/dark, theming | Themed colors in the document | Brand colors ✅; automatic light/dark ⏳ |
| Custom elements / extensions | `Custom` component + RC JSON (`RemoteComposeJsonParser`) | Custom components in raw RC JSON, reused by name and edited in the admin ✅; native views ⏳ |
| Loading new markup without release | Whole document per request; player `updateDocument` | Per screen ✅; live screens over WebSocket ✅ |
| Data from APIs | — (server-side) | HTTP data sources + field bindings + admin wizard ✅ |
| App chrome (top bar, tabs) | — (outside the document) | Per-screen toolbar (back/close, icon actions, hidden) + one bottom navigation per app, drawn natively by the app ([ADR 0061](docs/decisions/0061-native-app-chrome-toolbar-and-bottom-navigation.md)) ✅ |
| Visibility actions (analytics) | no equivalent found | Planned (SDK-side) ⏳ |
| Platforms: Android, iOS, web, KMP | Official player: Android only; community players exist ([rc-players](https://github.com/yschimke/rc-players) plays 13/13 demo screens) | Android ✅ (supported target; experimental iOS sample in [`examples/ios-preview/`](examples/ios-preview/README.md), [ADR 0041](docs/decisions/0041-experimental-ios-preview-via-rc-players.md)) |
| Playground / visual editor | — | `/admin` visual editor, drafts/history/rollback, component designer & real-player phone preview ✅ |

## Screenshots

### Admin panel — your team's CMS

Screens, data bindings, custom components and templates are edited in `/admin`; the phone frame is
the real Remote Compose player rendering the draft (optional `preview-renderer` service). The panel
uses the „granat + piasek" visual language ([ADR 0043](docs/decisions/0043-admin-granat-visual-language.md)):
warm sand / night navy, hairline cards, monospace data and badges, and a compact create bar
([ADR 0044](docs/decisions/0044-admin-compact-create-bar.md)) above the list instead of hero cards.

<table>
  <tr>
    <td align="center" width="50%"><img src="docs/images/admin/visual-editor.png" alt="Visual editor: component tree, generated property form and the real player's phone preview"><br>Visual editor with a live phone preview</td>
    <td align="center" width="50%"><img src="docs/images/admin/data-binding.png" alt="A screen bound to a live HTTP API (Open-Meteo) with a repeat over the daily forecast"><br>Screens bound to any HTTP API</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/admin/component-designer.png" alt="Component designer: layers, artboard, tools and the component on the phone"><br>Component designer → Remote Compose JSON</td>
    <td align="center"><img src="docs/images/admin/screens.png" alt="Screen list with phone thumbnails, drafts and publish state"><br>Screens with drafts, publish and history</td>
  </tr>
</table>

Regenerate them with `./scripts/admin-screenshots.sh` (server in admin mode with `examples/demo` +
the preview renderer in Docker; look at the PNGs before committing).

### On the device

Demo screens from [`demo/`](server-app/src/main/kotlin/io/composecast/server/demo/), rendered to Remote
Compose documents by the server SDK. The same `.rc` bytes are played on **Android** by the official
AndroidX player (`sdk-android`) and on **iOS** by the community
[rc-players](https://github.com/yschimke/rc-players) SwiftUI player in the experimental
[`examples/ios-preview/`](examples/ios-preview/README.md) app
([ADR 0041](docs/decisions/0041-experimental-ios-preview-via-rc-players.md)):

<table>
  <tr>
    <th>Android</th><th></th><th></th><th></th>
  </tr>
  <tr>
    <td align="center"><img src="compat-tests/src/test/screenshots/main.png" width="200" alt="Home screen"><br><code>main</code></td>
    <td align="center"><img src="compat-tests/src/test/screenshots/dashboard.png" width="200" alt="Dashboard with gauges, key figures and a sparkline"><br><code>dashboard</code> (RC canvas)</td>
    <td align="center"><img src="compat-tests/src/test/screenshots/collections.png" width="200" alt="Gallery, flow chips and grids"><br><code>collections</code></td>
    <td align="center"><img src="compat-tests/src/test/screenshots/custom.png" width="200" alt="Custom component written in raw Remote Compose JSON"><br><code>custom</code> (RC JSON)</td>
  </tr>
  <tr>
    <th>iOS (experimental)</th><th></th><th></th><th></th>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/ios/main.png" width="200" alt="Home screen on the iOS Simulator"><br><code>main</code></td>
    <td align="center"><img src="docs/images/ios/dashboard.png" width="200" alt="Dashboard on the iOS Simulator"><br><code>dashboard</code> (RC canvas)</td>
    <td align="center"><img src="docs/images/ios/collections.png" width="200" alt="Gallery, flow chips and grids on the iOS Simulator"><br><code>collections</code></td>
    <td align="center"><img src="docs/images/ios/custom.png" width="200" alt="Custom components on the iOS Simulator"><br><code>custom</code> (RC JSON)</td>
  </tr>
</table>

The device images are the golden files of the screenshot tests in `compat-tests` (all of them:
[`compat-tests/src/test/screenshots/`](compat-tests/src/test/screenshots/))
(Robolectric + [Roborazzi](https://github.com/takahirom/roborazzi), no emulator or network;
remote images are replaced by a generated gradient). CI fails when rendering changes. The iOS images
are manual iPhone 17 Pro Simulator captures (iOS 26.5, real remote images, not CI-tested); how to
retake them: [`examples/ios-preview/`](examples/ios-preview/README.md#screenshots).

#### Native toolbar and bottom navigation

The server describes the app's chrome as data — a toolbar per screen and one bottom navigation per
app — and each app draws it with its own toolkit: Material 3 on Android (`app-shell`), SwiftUI on
iOS. **None of it is in the Remote Compose document**
([ADR 0061](docs/decisions/0061-native-app-chrome-toolbar-and-bottom-navigation.md)). The demo has
four tabs; `main` adds Search and Reload actions, `onboarding` (a flow) swaps the back arrow for a
close icon and hides the tab bar:

<table>
  <tr>
    <th>Android</th><th></th><th>iOS (experimental)</th><th></th>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/chrome/android-home.png" width="200" alt="Android: Home with Search and Reload in the top app bar and four tabs"><br><code>main</code>: actions + tabs</td>
    <td align="center"><img src="docs/images/chrome/android-onboarding.png" width="200" alt="Android: Get Started with a close icon and no bottom bar"><br><code>onboarding</code>: close, no tabs</td>
    <td align="center"><img src="docs/images/chrome/ios-home.png" width="200" alt="iOS: Home with Search and Reload in the navigation bar and a tab bar"><br><code>main</code>: actions + tabs</td>
    <td align="center"><img src="docs/images/chrome/ios-onboarding.png" width="200" alt="iOS: Get Started with a close button and no tab bar"><br><code>onboarding</code>: close, no tabs</td>
  </tr>
</table>

```kotlin
screen("main") {
    title = "Home"
    toolbar = Toolbar(actions = listOf(
        ToolbarAction("search", "Search", Action.Navigate("search")),   // icon from ChromeIcons
        ToolbarAction("refresh", "Reload", Action.Reload),
    ))
    // …
}
screen("onboarding") { toolbar = Toolbar(navigation = ToolbarNavigation.Close); bottomBar = false /* … */ }
navigation(NavigationConfig(listOf(
    NavigationItem(id = "home", label = "Home", icon = "home", screen = "main"),
    NavigationItem(id = "dashboard", label = "Dashboard", icon = "list", screen = "dashboard"),
    // … 2–5 items, served by GET /navigation
)))
```

JSON: `"toolbar"` / `"bottomBar"` in the screen file and `navigation.json` next to `screens/`
([format](docs/screen-json-format.md#toolbar-and-bottom-bar-native-app-chrome-t-086-adr-0061)); in
admin mode the **Navigation** page and MCP `set_navigation`. Android SDK building blocks
(`ScreenDocument.chrome`, `rememberComposeCastTabs`): [SDK guide](docs/guides/android-sdk.md#toolbar-and-bottom-navigation-from-the-server-t-086).

```bash
./gradlew :compat-tests:verifyRoborazziDebug   # compare with the goldens
./gradlew :compat-tests:recordRoborazziDebug   # accept intentional changes, then commit the PNGs
```

### Remote Compose coverage

What the demo screens demonstrate, per RC capability group (full matrix with goldens and tasks:
[docs/remote-compose.md → Procedural catalog](docs/remote-compose.md#procedural-catalog--everything-rcscope-offers-verified-in-alpha23-sources-2026-11-07)):

| Group | Coverage |
|---|---|
| Containers / Flow / Adaptive | ✅ `layouts`, `collections`, `adaptive` |
| State (expand, visibility, slider, stepper) | ✅ `onboarding`, `interactive` |
| Text / Image / Decoration | ✅ `components`, `collections` |
| Size & layout modifiers / Scroll | ✅ `layouts`, `adaptive`, `collections`, `effects` (offset/zIndex) |
| Input & actions | ✅ `actions`, `interactive`, `host`, `effects` (long-press, double-tap, ripple opt-out, haptics) |
| Effects (graphicsLayer) | ✅ `effects` (alpha, rotation, scale, translate) |
| Accessibility | ✅ image alt/roles + admin semantics fields (T-016) |
| Theming light/dark | ✅ brand colors + `darkTheme` |
| Canvas (gauges, charts, designer) | ✅ `dashboard`, `custom` |
| Dynamic & host values | ✅ `dashboard`, `interactive`, `host` (clock/conditions ⏳ T-020) |
| Text input / native views | ✅ `textField` (RC `TextInputLayout`, T-021); `CustomComponent` deferred |
| Swiped pages | ✅ `carousel` (stops on a page, dots, T-106) |
| A screen inside others | ✅ `include` (a shared part with params and data of its own, T-109) |
| Sensors | ✅ `tilt` (layers and a card that follow the phone, T-107) |
| Sound and particles | ✅ `reactions` (a sound or confetti after a tap, T-108) |
| 3D models | ✅ `model3d` (`.glb` files, turned with a finger or by a value, T-105) |
| Exotic (3D primitives, particles, sound, macros) | ⏳ T-022 |

### Performance

A server with 4 JSON screens backed by live [Open-Meteo](https://open-meteo.com) data sources (Docker on an
Apple-silicon Mac, `ab -c 10`, 2026-11-18):

| Measurement | Result |
|---|---|
| `GET /screens/main`, data cached (1,000 requests) | p50 3 ms, p95 6 ms, p99 9 ms, ~2,600 req/s |
| `GET /screens/main`, cache miss (40 places → Open-Meteo each time) | p50 47 ms, p95 53 ms |
| Document size | `main` 3.1 KB, `hourly` (24 rows) 9.0 KB, `daily` 4.2 KB, `cities` 3.2 KB |
| Memory, `-Xmx128m`, 12,000 requests | RSS steady at 253–261 MB, no errors |
| Memory, image default (`MaxRAMPercentage=75`) | RSS grows with load (930 MB after 4,500 requests on a 6.8 GB VM) — heap ergonomics, not a leak: cap it with `JAVA_OPTS` on a small VPS ([install-server](docs/playbooks/install-server.md#settings-env)) |

## Architecture

```
┌──────────────────────────── Server (JVM) ────────────────────────────┐
│  server-app (Ktor) + server-admin (/admin visual editor & preview)   │
│    ──► sdk-server: DSL / JSON → Remote Compose binary document       │
│    ──► server-store (SQLite) · app-templates · preview-renderer      │
└──────────────────────────────────────────────────────────────────────┘
                                  │  HTTP (application/octet-stream) / WebSocket
                                  ▼  (Remote Compose binary document)
┌──────────────────────────── Android ─────────────────────────────────┐
│  app-template / your app ──► sdk-android (ComposeCastView / Flow)    │
│                               ──► RemoteComposePlayer                │
│                     button taps come back as typed host actions      │
└──────────────────────────────────────────────────────────────────────┘
```

## Defining screens

```kotlin
val registry = composeCast {
    brand(name = "ComposeCast Demo", primaryColor = "#6200EE", secondaryColor = "#03DAC6")

    screen("main") {
        title = "Home"
        text("Welcome to ComposeCast", style = "h1")   // h1 | h2 | h3 | body | caption
        image("https://picsum.photos/400/200", alt = "Hero image")
        model3d("https://example.com/chair.glb", alt = "Oak chair")   // turned with a finger
        carousel(pageFraction = 0.85f) {                     // swiped sideways, stops on a page
            card { text("Offer 1") }
            card { text("Offer 2") }
        }
        include("help")                                      // the components of another screen
        expandable("How it works") { text("Toggled locally on the device — no server request.") }
        button("Get started", action = "navigate:onboarding")
        row(spacing = 12) {                                // column | row | box (ADR 0020)
            column(modifier = Modifier(weight = 1f, padding = Padding(12), background = "#FFFFFF",
                cornerRadius = 16, border = Border(1, "#D0C8DC"), action = Action.Navigate("detail"))) {
                text("Card", style = "h3")
            }
        }
    }
}
```

Actions are typed (`io.composecast.protocol.Action`): `Action.Navigate("movie", mapOf("id" to "42"))`,
`OpenUrl`, `Reload`, `Track`, `Custom`. The wire form also works as a string:
`navigate:<screen>`, `open_url:<url>`, `reload:`, `track:<event>`, `custom:<payload>`.
Containers (`column`, `row`, `box`) and one `modifier` on every component — size, weight, padding,
background, rounded/circle clip, border, tap action — follow a fixed box model
([ADR 0020](docs/decisions/0020-component-tree-and-modifiers.md); JSON form in `protocol/AGENTS.md`).
Invalid definitions (unknown style or action, duplicate id, bad color, `weight` outside a row or
column, nesting deeper than 32) fail at server start with the JSON path.

Anything the built-in components cannot draw — any shape, gradient or vector icon — is a **custom
component**: written once in raw Remote Compose JSON with typed params, saved as
`components/<id>.json` (or in the admin's **Components** page) and used by name, `custom("parcel-tile",
mapOf("title" to "Paczka w drodze", "action" to "navigate:parcels"))` / `{"type": "custom", …}`
([format](docs/screen-json-format.md#custom-components-t-049-adr-0033), [ADR 0033](docs/decisions/0033-custom-components-raw-rc-json.md)).

Screens can depend on the request: `dynamicScreen` is rendered per request from the query
parameters that `Action.Navigate` params become (`GET /screens/echo?word=hi`):

```kotlin
dynamicScreen("echo") { ctx ->
    text(ctx.param("word"), style = "h2")   // missing ?word= → HTTP 400
    button("Again, louder", Action.Navigate("echo", mapOf("word" to ctx.param("word") + "!")))
}
```

Demo screens live in `server-app/src/main/kotlin/io/composecast/server/demo/` (one file per screen, registered in `Screens.kt`).

The DSL builds a serializable `ScreenDefinition`; the same screens can be JSON files, one
`<id>.json` per screen, loaded with `composeCast { screensFrom(Path.of("screens")) }`:

```json
{
  "id": "main",
  "title": "Home",
  "components": [
    { "type": "text", "text": "Welcome to ComposeCast", "style": "h1" },
    { "type": "image", "url": "https://picsum.photos/400/200", "alt": "Hero image" },
    { "type": "button", "label": "Get started", "action": { "type": "navigate", "screen": "onboarding" } }
  ]
}
```

Both paths render byte-identical documents (`JsonScreensTest`). JSON errors name the file and the
JSON path, e.g. `main.json: … subclass 'carousel' is not found … at path: $.components[1]`.
Format reference: [docs/screen-json-format.md](docs/screen-json-format.md).

### Data from external APIs

A screen can declare HTTP **data sources** and bind fields to the JSON responses — no Kotlin, so
the same works from JSON files or the `/admin` data wizard. The server fetches (in parallel, with
per-source timeout and cache), binds and renders per request; API keys never reach the app:

```json
{
  "id": "weather",
  "title": "{{params.city}}",
  "params": { "lat": { "default": "52.52" }, "lon": { "default": "13.41" }, "city": { "default": "Berlin" } },
  "data": { "meteo": { "url": "https://api.open-meteo.com/v1/forecast?latitude={{params.lat}}&longitude={{params.lon}}&current=temperature_2m,weather_code&daily=temperature_2m_max,temperature_2m_min&timezone=auto", "cacheSeconds": 600 } },
  "lookups": { "wmo": { "0": "Clear sky", "3": "Overcast", "*": "Changing weather" } },
  "components": [
    { "type": "text", "style": "h1", "text": "{{meteo.current.temperature_2m | round}}{{meteo.current_units.temperature_2m}}" },
    { "type": "text", "text": "{{meteo.current.weather_code | lookup:wmo}}" },
    { "type": "repeat", "as": "d", "limit": 3,
      "items": { "day": "meteo.daily.time", "max": "meteo.daily.temperature_2m_max" },
      "template": [ { "type": "text", "text": "{{d.day | date:'EEEE'}}: {{d.max | round}}°" } ] }
  ],
  "error": [ { "type": "button", "label": "Retry", "action": { "type": "reload" } } ]
}
```

`GET /screens/weather?lat=52.23&lon=21.01&city=Warsaw` changes the data. Filters: `round`, `date`,
`lookup`, `default`, `upper`, `lower`, `append` (arguments may be paths: lookups by two values); secrets as `{{secret.KEY}}` from `COMPOSECAST_SECRET_KEY`
(source URLs/headers only). Full grammar: [docs/screen-json-format.md](docs/screen-json-format.md);
live demo: `examples/demo/screens/data.json` ("Live data" on the home screen).

## Modules

| Module | Description |
|---|---|
| `protocol` | Screen model (`ScreenDefinition`, JSON format), typed actions, headers, brand types |
| `sdk-server` | DSL & JSON → Remote Compose document renderer, data sources, live updates |
| `server-app` | Ktor HTTP/WebSocket server |
| `server-store` | Admin database (SQLite): screens with drafts & history, users, sessions, settings |
| `server-admin` | Web admin panel at `/admin`: visual editor, data wizard, component designer, templates |
| `app-templates` | Bundled starter app templates (News, Shop, Events, Weather, Blank) |
| `preview-renderer` | Optional service rendering real Remote Compose player PNGs for the admin phone preview |
| `sdk-android` | Android SDK (`ComposeCastView`, `ComposeCastFlow`, `ComposeCastNavigator`) + Remote Compose player |
| `app-shell` | Turnkey Android app shell (activity, back stack, states, action routing) |
| `app-preview` | Generic Preview app that connects to any compose-cast server |
| `gradle-plugins` | `io.composecast.app` Gradle plugin: `compose-cast.properties` → branded app |
| `app-template` | Demo Android app built like an app repository (plugin + properties) |
| `compat-tests` | Screenshot tests: server document → Android player, golden PNGs used in this README |

## Quick start

**Deploying an app's backend** (VPS, no clone or build — like Immich): see the
[install playbook](docs/playbooks/install-server.md):
`docker-compose.yml` + `.env` from GitHub Releases, image `ghcr.io/ljarka/compose-cast-server`,
optional HTTPS with Caddy.

Developing compose-cast itself:

Server with Docker — no JDK, Gradle or Kotlin needed (serves the JSON screens in `examples/demo`):

```bash
docker compose up -d
curl http://localhost:8080/screens                 # ["actions","adaptive","collections","components","dashboard","data","layouts","main","onboarding"]
COMPOSECAST_SCREENS=/path/to/data docker compose up -d   # your own screens/<id>.json + brand.json
docker compose logs server                         # edits are reloaded within ~3 s; an invalid file is reported here (file + JSON path)
```

The image (`server-app/Dockerfile`) is multi-arch: `docker buildx build --platform
linux/amd64,linux/arm64 -f server-app/Dockerfile .`

Server from source (built-in demo screens from `Screens.kt`):

```bash
./gradlew :server-app:run
curl http://localhost:8080/screens                 # main, layouts, data, onboarding, actions, components, … (Screens.kt)
curl http://localhost:8080/screens/main/debug      # human-readable document tree
```

Without Kotlin — serve screens from JSON files (`<dir>/screens/<id>.json`, optional
`<dir>/brand.json`; an invalid file stops startup with the file and JSON path):

```bash
COMPOSECAST_DATA_DIR=examples/demo ./gradlew :server-app:run    # PORT=8080 by default
```

| Endpoint | Response |
|---|---|
| `GET /health` | `ok` |
| `GET /brand` | Brand JSON |
| `GET /screens` | JSON list of screen ids |
| `GET /screens/{id}?k=v` | Remote Compose document; query = screen params; title in `X-Composecast-Screen-Title`; `ETag` (`If-None-Match` → `304`) |
| `GET /screens/{id}/debug` | Decoded document as text |

Android (emulator; it reaches the server at `http://10.0.2.2:8080`):

1. Keep the server running.
2. Open the project root in Android Studio and run the **app-template** configuration,
   or `./gradlew :app-template:installDebug`.

Cleartext HTTP is allowed only in debug builds and only for local addresses.

### Make your own app

Three Android integration paths, from no code to full control:

1. **Preview app** — the generic [Preview app](app-preview) connects to any compose-cast server
   (typed address or `composecast://connect` link); for trying screens, not for shipping. Its chat
   icon creates screens **from the phone**: sign in with an admin account, describe the screen, see
   every version as a real Remote Compose document in the chat, tap Publish. The chat itself is
   [A2UI](docs/a2ui.md) built by the server ([app-authoring](app-authoring)):

   <table>
     <tr>
       <td align="center" width="50%"><img src="docs/images/preview/authoring-chat.png" width="260" alt="Authoring chat: the AI's answer, the screen it made as a Remote Compose preview, suggestions and a Publish card"><br>One AI turn: text, its screen (RC), suggestions, Publish</td>
       <td align="center" width="50%"><img src="docs/images/preview/authoring-history.png" width="260" alt="Chat history with two versions of the screen, one per AI turn"><br>The history keeps every version</td>
     </tr>
   </table>
2. **Your Android app** — start from the Hello World template (below): one `MainActivity` with the SDK.
3. **Android SDK** — embed server-driven screens in your own Compose app:
   **[SDK guide](docs/guides/android-sdk.md)** (`ComposeCastView`, `ComposeCastFlow`,
   `ComposeCastClient`), runnable sample in
   [`distribution/android-sdk-sample/`](distribution/android-sdk-sample), verified in CI with R8
   (`./scripts/verify-sdk-consumer.sh`).

**Start an Android app** from the Hello World template ([ADR 0058](docs/decisions/0058-app-template-is-a-plain-android-app.md)):
download `android-app.zip` from the [latest release](https://github.com/ljarka/compose-cast/releases/latest)
(SDK version filled in) or copy [`distribution/android-app/`](distribution/android-app). It is a plain
Android project with its own Gradle wrapper and one `MainActivity` that shows your server's home
screen. `./gradlew installDebug` runs it on the emulator; its README lists what to rename. Then the
[SDK guide](docs/guides/android-sdk.md) and the [new app repository playbook](docs/playbooks/new-app-repository.md).

**Zero-code alternative** (apps that are only server screens): `android-app-no-code.zip` /
[`distribution/android-app-no-code/`](distribution/android-app-no-code) is one Gradle plugin and one
properties file. `compose-cast.properties` holds name, `applicationId`, server URL, native frame
colors and an optional launcher icon; the `io.composecast.app` plugin adds the app shell
(`io.composecast:app-shell`). It cannot hold app code (on-device data, native screens). Inside this
repository the demo app is built the same way, and any other properties file can be pointed at it:

```bash
./gradlew :app-template:installDebug -Pcomposecast.appConfig=../my-app/compose-cast.properties
```

Apps with different `applicationId`s install side by side. A missing or invalid key fails the build
and names the key. Release builds require an `https://` server URL. Screen content colors come
from the server's brand (`GET /brand`), not from this file.

## Requirements

- JDK 21
- Android SDK with platform 37 (installed automatically by the Android Gradle Plugin)
- Android 8.0 (API 26) or newer on the device

## Roadmap

The plan — a complete Remote Compose showcase, one click away and ready for a talk — is in
**[specs/roadmap.md](specs/roadmap.md)** (with the [mission](specs/mission.md) and the
[tech stack](specs/tech-stack.md)). What already works, feature by feature:
[docs/feature-checklist.md](docs/feature-checklist.md).

## References

- [DivKit — the model this project follows](https://divkit.tech/docs/en/)
- [Open-Meteo](https://open-meteo.com), [TVMaze API](https://www.tvmaze.com/api) — keyless APIs for the sample apps
- [Remote Compose — official guide](https://developer.android.com/develop/ui/compose/system/remote-compose)
- [AndroidX releases — compose-remote](https://developer.android.com/jetpack/androidx/releases/compose-remote)
- [armcha/remotecompose — web editor + JVM converter + Android player](https://github.com/armcha/remotecompose)
- [camaelon/remotecompose-experiments — multi-platform players](https://github.com/camaelon/remotecompose-experiments)
- [android/skills — AI-optimised Android skill files](https://github.com/android/skills)

## License

Apache 2.0 — see [LICENSE](LICENSE).
