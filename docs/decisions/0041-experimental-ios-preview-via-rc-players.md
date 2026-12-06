# 0041 — Experimental iOS preview app via `yschimke/rc-players` (amends 0022)

- Status: Accepted (owner, 2026-12-06)
- Date: 2026-12-06
- Amends: [0022](0022-android-only.md) — Android stays the primary, CI-tested target; an
  experimental SwiftUI iOS preview sample now lives in `examples/ios-preview/`

## Context

[T-067](../tasks/T-067-community-players-spike.md) tested five community Remote Compose players
against all 13 `compose-cast` demo screens (RC `1.0.0-alpha25`). One of them —
[yschimke/rc-players](https://github.com/yschimke/rc-players) (`v4.6.0`, Apache-2.0, actively
maintained) — loaded and rendered **13/13** demo screens pixel-faithfully on Desktop JVM and
rendered `main`, `dashboard`, `custom`, and `interactive` pixel-faithfully on **iOS 26.5 Simulator**
(iPhone 17 Pro, Xcode 26.6) via its published SwiftPM `RcComposePlayer.xcframework` with zero Kotlin
toolchain in the iOS project.

## Decision

1. Keep **Android** (`sdk-android` on the official AndroidX player) as the only supported,
   CI-tested, published client target ([ADR 0001](0001-remote-compose-wire-format.md),
   [ADR 0022](0022-android-only.md)).
2. Keep a minimal, self-contained SwiftUI iOS sample in `examples/ios-preview/` (`project.yml` +
   Swift sources, no generated `.xcodeproj` or binaries in git) consuming
   `yschimke/rc-players` via SwiftPM (`RcComposePlayerSwiftUI`).
3. Do not add macOS/Xcode jobs to Linux CI and do not publish a `compose-cast` Swift package until
   a real iOS integration is needed.

## Consequences

- Developers with a Mac + Xcode can run any `compose-cast` server screen on an iOS Simulator in
  two commands (`xcodegen generate && open ComposeCastIosPreview.xcodeproj`), demonstrating that the
  `.rc` wire format works beyond Android.
- Zero impact on `./scripts/verify.sh` or Linux CI; `examples/ios-preview/` is not a Gradle module.
- A future production `sdk-ios` (with WebSocket live updates, host variables, and SwiftPM
  distribution) remains a separate decision and ADR.

## How to verify it still holds

On macOS with Xcode and `xcodegen`: `cd examples/ios-preview && xcodegen generate`, build and run
against `./gradlew :server-app:run` on an iPhone Simulator; `./scripts/verify.sh --quick` stays
green without Xcode.
