# Experimental iOS Preview (`compose-cast`)

Minimal SwiftUI iOS app that fetches binary Remote Compose (`.rc`) screens from a `compose-cast`
server and renders them with [yschimke/rc-players](https://github.com/yschimke/rc-players)
(`RcComposePlayerSwiftUI` XCFramework via SwiftPM — no Kotlin toolchain needed in Xcode).

See [ADR 0041](../../docs/decisions/0041-experimental-ios-preview-via-rc-players.md) and
[docs/remote-compose.md](../../docs/remote-compose.md#community-players).

## Prerequisites

- macOS on **Apple Silicon** with Xcode 16+ and an iOS Simulator runtime (the rc-players
  XCFramework ships an arm64-only simulator slice, so `project.yml` excludes `x86_64`)
- [XcodeGen](https://github.com/yonaskolb/XcodeGen): `brew install xcodegen`
- A running `compose-cast` server on `http://127.0.0.1:8080`:
  ```bash
  ./gradlew :server-app:run
  ```

## Run on iOS Simulator

```bash
cd examples/ios-preview
xcodegen generate
open ComposeCastIosPreview.xcodeproj
```

Select an iPhone Simulator and press **Run (⌘R)**.

- Tap the gear icon in the top-right toolbar (or **Change server** on an error screen) to point
  the app at any compose-cast server URL; the URL is saved in `UserDefaults`, the start screen is
  loaded from `GET /brand` (`homeScreen`, falling back to `main`), and the **Screens** menu loads
  the server's `/screens` list automatically.
- Use the **Screens** menu in the top-right toolbar to jump between screens, or tap buttons
  inside screens (`navigate:`, `back`, `reload`, `open_url:` are handled via `onEvent`).
- **Native chrome** (T-086, [ADR 0061](../../docs/decisions/0061-native-app-chrome-toolbar-and-bottom-navigation.md)),
  drawn with SwiftUI, never in the RC document:
  - `GET /navigation` with 2–5 items = a `TabView`, one back stack per tab; tapping the selected
    tab again goes back to its first screen. No items, an older server (404) or a
    `COMPOSECAST_SCREEN` that is not a tab's screen = one stack, no bar.
  - `X-Composecast-Screen-Title` is the navigation title; `X-Composecast-Screen-Chrome` gives the
    toolbar: `navigation` (`auto` back chevron, `close` X, `none`), up to 3 icon actions
    (`navigate`, `reload`, `open_url`, `event`; `track`/`custom` show up as the last event),
    `hidden` (no navigation bar; the Preview controls move to a floating ⋮) and `bottomBar: false`
    (tab bar hidden on that screen).
  - Catalog icons (`ChromeIcons.NAMES`) map to SF Symbols in `Sources/Chrome.swift`; an unknown name
    shows its label. With screen actions, the Preview controls (Screens, Reload, Server settings)
    move to a ⋮ menu next to them.
- Live screens (such as `live` or admin draft previews advertising `X-Composecast-Live`) connect to
  `/screens/<id>/live` over WebSocket and update automatically while the app is active.
- **Live links and publishes** (`/updates`, [ADR 0065](../../docs/decisions/0065-live-links-and-updates.md)): the
  app starts over when the link shows another app and reloads in place after a publish.
- **Text inputs** (`textField`, [ADR 0056](../../docs/decisions/0056-text-input-and-rc-version-gate.md)) are edited in
  place: `configureTextInput` of the player's controller (`Sources/TextInputs.swift`) turns that on and reports the
  text, which replaces `{{inputs.x}}` in the document's actions. A new document closes the keyboard and loses the tap in
  progress, so a new version of a screen (live data, a publish) waits until the user has finished; the typed text stays.
- **3D models** (`model3d`, [ADR 0070](../../docs/decisions/0070-3d-models-from-glb-files.md)) are not supported: the
  SwiftUI player has no switch for its 3D extension, so a screen with a model does not open.
- **`carousel`** ([ADR 0071](../../docs/decisions/0071-carousel-that-rests-on-pages.md)) has not been checked with the SwiftUI
  player.
- **Events** go to `POST /events` ([ADR 0067](../../docs/decisions/0067-app-events-to-a-webhook.md)).
- **Show preview controls** off (Server settings, or the iOS Settings app) hides everything but the server's
  screens, for a phone on a stand. On a real iPhone set your team in Xcode and `CODE_SIGNING_ALLOWED` to `YES`.
- Optional scheme environment variables (override the saved URL/screen):
  - `COMPOSECAST_URL` (default `http://127.0.0.1:8080`)
  - `COMPOSECAST_SCREEN` (default `main`)

## Screenshots

The iOS row of the root [README](../../README.md#on-the-device) (`docs/images/ios/*.png`) and the iOS
half of its toolbar/tab bar table (`docs/images/chrome/ios-*.png`) were taken
on an iPhone 17 Pro Simulator (iOS 26.5) against the DSL demo (`./gradlew :server-app:run`, not a
Docker `examples/demo` server, so the screens match the Android goldens). To retake them:

```bash
# server on a free port, e.g. 8091
PORT=8091 ./gradlew :server-app:run

# build once (from examples/ios-preview), then install on the booted simulator
xcodegen generate
xcodebuild -project ComposeCastIosPreview.xcodeproj -scheme ComposeCastIosPreview \
  -destination 'generic/platform=iOS Simulator' -derivedDataPath build build
xcrun simctl install booted build/Build/Products/Debug-iphonesimulator/ComposeCastIosPreview.app
xcrun simctl status_bar booted override --time 9:41 --batteryState charged --batteryLevel 100

for s in main dashboard collections custom; do
  xcrun simctl terminate booted io.composecast.preview.ios
  SIMCTL_CHILD_COMPOSECAST_URL=http://127.0.0.1:8091 SIMCTL_CHILD_COMPOSECAST_SCREEN=$s \
    xcrun simctl launch booted io.composecast.preview.ios
  sleep 6 && xcrun simctl io booted screenshot ../../docs/images/ios/$s.png
done
sips -Z 1310 ../../docs/images/ios/*.png   # keep the repository small; look at the PNGs before committing
```

`main` and `dashboard` are tabs of the demo's navigation, so they show the tab bar; `collections`
and `custom` are not, so the app shows them alone. The chrome pair: `main` as above saved as
`chrome/ios-home.png`; `chrome/ios-onboarding.png` is `main` after tapping **Get started** (by hand
or with a Maestro `tapOn: "Get started"` flow), then the same `screenshot` + `sips` steps. The
Android half comes from the demo app on the emulator
([playbook](../../docs/playbooks/verify-on-emulator.md); `adb exec-out screencap -p`).
