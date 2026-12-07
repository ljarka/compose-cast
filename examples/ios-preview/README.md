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
- Live screens (such as `live` or admin draft previews advertising `X-Composecast-Live`) connect to
  `/screens/<id>/live` over WebSocket and update automatically while the app is active.
- Optional scheme environment variables (override the saved URL/screen):
  - `COMPOSECAST_URL` (default `http://127.0.0.1:8080`)
  - `COMPOSECAST_SCREEN` (default `main`)

## Screenshots

The iOS row of the root [README](../../README.md#on-the-device) (`docs/images/ios/*.png`) was taken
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
