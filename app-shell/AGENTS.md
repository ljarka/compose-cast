# app-shell — AGENTS.md

The app every compose-cast Android app runs (T-024, [ADR 0018](../docs/decisions/0018-distribution-like-immich.md)):
one activity that fetches the server's screens and plays them, with navigation/back stack,
loading/error states and action routing. Published as `io.composecast:app-shell`; apps get it
through the `io.composecast.app` Gradle plugin ([gradle-plugins](../gradle-plugins/AGENTS.md)) and
contain no Kotlin. For SDK details read `sdk-android/AGENTS.md`.

## Files

| File | Purpose |
|---|---|
| `ComposeCastActivity.kt` | Launcher activity: reads config from resources, `ShellLaunch` → server + linked screen, `onNewIntent` (connect links, `OpenRequest.next`, `PreviewNotification` control actions), status bar style; Preview app (`PreviewServerHost`) resolves `GET /apps`, posts `PreviewNotificationEffect`, remembers the chosen app per server; `ActiveAppHost` creates a client per `clientUrl` (`key(clientUrl)`) |
| `ComposeCastApp.kt` | `ComposeCastApp` composable: Material 3 frame around the SDK's `ComposeCastFlow` + `rememberComposeCastNavigator` (T-060) — home screen from `/brand`, draft preview links, title, Material loading/`ErrorState` slots, snackbars, `PreviewSettingsScreen` (server + "Create app" above App picker from `/apps`, T-093), Preview notification action routing (`PreviewNotificationState`); `frameColorScheme` |
| `ShellChrome.kt` | T-087 (ADR 0061, ADR 0064): the native chrome from the server — `FrameTopBar` (100% controlled by the server/admin panel: navigation icon, title and toolbar actions only), `FrameNavigationBar` (`ComposeCastTabs`), `ChromeStatusBar` (status bar icons by what is under them), `PreviewFallbackMenu` (translucent floating fallback menu when Preview notifications are denied), `refreshNavigation`, `rememberShownChrome` + `rememberShownTitle` (cached per screen id) |
| `PreviewNotification.kt` | ADR 0064: parses Preview notification action intents (`PreviewControls`), builds Android notification settings intent, and drives the foreground-only (`ON_START`–`ON_STOP`) lifecycle (`PreviewNotificationEffect`) delegating posting to `ShellExtension` so branded apps contain zero notification posting bytecode |
| `ShellState.kt` | T-056: the shell's decisions without Android/Compose — `ShellLaunch.of` (configured server, or Preview link / stored server; a link's screen not reopened after rotation), `OpenRequest` (+ `next`, `shouldOpen`), `reloadChecksHome`, `frameTitle` (T-043 + "Preview · …" for `PreviewIds`), `errorText`, `unreachableHint`, T-087: `navigationIconName`, `shownChrome`, ADR 0064: `PreviewControlAction`, `PreviewControlRequest`, `previewNotificationText`; tested by `ShellStateTest` (JVM) |
| `ShellExtension.kt` | T-079 / T-092 / ADR 0064: `PreviewControls` intent contract + `ShellExtension` (icon, label, `shortLabel`, notification hooks, full-screen `Content(serverRootUrl, appSlug, client, onClose)`) — loaded only in the Preview app (`composecast_preview`) via manifest meta-data `io.composecast.shell.EXTENSION`; the shell knows no extension by name. The one extension: `app-authoring` |
| `PreviewConnection.kt` | Preview app (T-045, T-093): `PreviewLink.parse` (`composecast://connect?url=…[&screen=…]`), `PreviewLink.normalize` (typed address; no scheme = https), `PreviewServerStore` (SharedPreferences: `serverUrl` + per-server `appSlug(serverRootUrl)`) |
| `PreviewApps.kt` | Preview app (T-093, ADR 0062): `PreviewAppResolver.resolve` splits a linked or typed URL into `(serverRootUrl, appSlug)` by probing `GET /apps` (`HttpAppsProbe`), handles 0 apps (`emptyServer`), a linked app that was deleted (the server's remembered/default app), and older or unreachable servers (the URL as-is or the app remembered for it, `verified = false`: `PreviewServerHost` in `ComposeCastActivity.kt` retries with backoff); a resolved `/{slug}` link is stored as its server root so the app chosen in Settings wins on restart; tested by `PreviewAppResolverTest` |
| `ConnectScreen.kt` | Preview app without a server: how to connect + address field; `ServerPasswordScreen` for a locked server (T-101, ADR 0069; password kept per server in `PreviewServerStore`) |
| `AndroidManifest.xml` | `INTERNET`, application label/icon/theme/`networkSecurityConfig`, the launcher activity (`singleTop`), the `ConnectLink` alias (`composecast://connect`, enabled only by `@bool/composecast_preview`) — merged into every app |
| `res/values/composecast_config.xml` | **Defaults** of the values the plugin overrides: `app_name`, `composecast_server_url`, `composecast_frame_primary`, `composecast_frame_background`, `composecast_preview` (bool) |
| `res/values/themes.xml` | `Theme.ComposeCast`: window/splash background = `composecast_frame_background` |
| `res/xml/composecast_network_security_config.xml` | https only; the plugin overrides it in debug builds (cleartext to 10.0.2.2/localhost/127.0.0.1) |
| `res/mipmap-anydpi/ic_launcher.xml`, `res/drawable/ic_launcher_foreground.xml` | Default adaptive icon (cast glyph on `composecast_frame_primary`); overridden by `app.icon` |

## Configuration contract (with the plugin)

The shell never reads `BuildConfig` (a library has none for the app): every per-app value is an
**app resource that overrides the library default** (`resValue` in the app module wins over library
resources). Renaming one of these resources is a breaking change for the plugin — change both in
the same commit and keep the plugin and shell versions equal (the plugin adds the shell in its own
version).

## Architecture

```
ComposeCastActivity (config: getString/getColor of the resources above)
 └── ComposeCastApp (Composable): Scaffold + screen's TopAppBar + NavigationBar + SnackbarHost (Material 3)
      └── ComposeCastFlow(client, navigator)            ← sdk-android public API (T-060, ADR 0035)
           ├── navigator = one back stack (no /navigation items): rememberComposeCastNavigator(startScreen = null);
           │              replaceRoot(brand home) — or the selected tab's: rememberComposeCastTabs (T-087)
           ├── loading  → CircularProgressIndicator
           ├── error    → Http: "Server error <status> for screen '<id>'"; UpgradeRequired; Network:
           │              "Cannot reach <url>"; Retry = reload()
           └── ready    → the SDK plays the screen (live screens, Back, saved back stack)
```

- **Dogfooding (T-060):** the shell has no fetching, back stack, live-screen or player code of its
  own — only what an external app would add around `ComposeCastFlow`. A gap found here is fixed in
  `sdk-android`, not worked around.
- Back stack: the SDK's navigator (`Action.Navigate` entries, saved as `ActionCodec` strings →
  survives rotation; system Back pops).
- Action routing: `onAction` handles `Reload` (`reload()`: at the home screen re-reads `/brand` first,
  so a new home published in the admin replaces it), `Track` (no-op, analytics hook), `Custom`
  (snackbar); `Navigate` and `OpenUrl` use the flow's defaults (`onOpenUrl`: `ACTION_VIEW`, no app →
  snackbar). Unknown actions never arrive (`sdk-android` drops them).
- Refresh and Retry call the same `reload()`.
- Top app bar title: the screen's `title` from the document, or `app_name` while loading/on error (never the raw screen id). T-043.
- Chrome (T-087, ADR 0061): each screen's `toolbar` (hidden = no top app bar; `navigation` auto/close/none;
  actions go through the shell's `onAction` handling, then `ComposeCastNavigator.perform`) and `bottomBar`;
  the last shown chrome stays while the next screen loads. With `/navigation` items: one flow per tab
  (`key(selectedId)`), Back at a tab root → first tab; `/navigation` reloads on Refresh and resume.
- Frame colors: top app bar = primary (title black/white by luminance), loading/error background =
  background; status bar icons light/dark by the primary's luminance (`enableEdgeToEdge`). Content
  colors are the server's brand, painted by the RC document.
- Server URL is state: `app.serverUrl`, or in the Preview app the linked/typed one (null → `ConnectScreen`).
  `key(url)` gives each server a new client and back stack; "Change server" (Preview only) forgets
  it. A connect link while running arrives in `onNewIntent` (`singleTop`). A link's `screen`
  (draft preview, B2) is pushed on top of `main` via `OpenRequest` (seq: each scan counts; not again
  after a rotation).
- Config is `lazy`: resources are not available before `onCreate`.

## Build

```bash
./gradlew :app-shell:assembleDebug :app-shell:lintDebug :app-shell:testDebugUnitTest   # PreviewLinkTest
./gradlew :app-template:installDebug     # the shell runs in the demo app
```

## Constraints

- `minSdk = 26` (`remote-player-view`, [ADR 0005](../docs/decisions/0005-player-view-wrapper.md));
  no RC imports — only `sdk-android` public API ([ADR 0002](../docs/decisions/0002-confine-restricted-remote-compose-api.md)).
- Activity class `io.composecast.shell.ComposeCastActivity` is part of the contract (adb/Maestro,
  deep links later): `adb shell am start -n <applicationId>/io.composecast.shell.ComposeCastActivity`.
