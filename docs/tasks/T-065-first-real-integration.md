# T-065 — First real integration: an existing Android app embeds `sdk-android`

Status: later ([ADR 0076](../decisions/0076-showcase-of-remote-compose-first.md)) — when resumed, the owner decides the release signing key and how the APK reaches its users · Roadmap: I3 (success criterion 1) · Depends on: T-061 (SDK guide + sample), T-068 (mixed apps) · Module: external repository (+ generic fixes in sdk-android, sdk-server, protocol)

## Goal

One screen of a real Android app outside this repository is served by a compose-cast server and
reaches that app's users. This is the first external use of the SDK
([ADR 0040](../decisions/0040-developers-first-and-remote-compose-showcase.md)).

## Why

Every feature so far was planned without an external user; the weather app (T-025) only proved
the zero-code path. A real app shows which SDK and screen-model gaps matter.

## Owner decision (2026-12-22)

- App: the owner's **Address-book** app (`address-book-app`, its own directory outside this
  repository), all of its screens: contacts list, `contact-new-{pl,fr,nl}`, detail, about.
- Server: the owner's `address-book-server` (admin mode, v0.23.0), public over HTTPS.
- Limit: the app was started from `distribution/android-sdk-sample` (T-085), so it does not show the
  gaps of embedding the SDK into an older app with its own architecture.

## Progress (2026-12-22)

SDK in the app `0.19.0` → `0.23.0` (the server's release). Release build with R8 (signed with the
debug key for the test only) on the emulator: list, NL validation errors, save, shipping label,
PL/FR forms, tabs and the contact after a restart all work.

| Measure | Value |
|---|---|
| First content, cold start (emulator, 5 runs, screen recording) | 1.18–1.72 s, median 1.33 s (activity drawn after 0.35–0.59 s) |
| APK size added by the SDK (release, R8, against the same app shell without it) | about 0.9 MB (1,266,401 → 2,167,708 bytes) |
| Document size | list 136,132 bytes (27,688 gzipped); forms about 5.6 KB; detail 1.2 KB; about 1.0 KB |
| Integration time | not measured (the app existed before this task) |

Gaps found: documents are sent uncompressed (T-102); no plural forms for on-device counts,
"1 contacts" (T-103); `GET /version` always answers `1.0.0`, so a developer cannot tell which SDK
release to use (T-104).

Still open: a release key and a way to the users' phones (owner); first frame on a real device;
the measurements in the SDK guide.

## Design

- Follow only `docs/guides/android-sdk.md` from T-061; every point where the guide is not enough is a
  doc fix in this repository.
- The app depends on the published `io.composecast:sdk-android`; no copy of compose-cast code in the
  app. App-specific screens live in the app's server data directory (ADR 0017).
- Every missing feature becomes a generic task here (component, binding, SDK hook), never app code.
- Measure: document size, time to first frame on a real device, APK size delta of the SDK.

## Acceptance criteria

- The screen ships in a release build of the app and is served by compose-cast.
- A list of gaps found, each either fixed (with commit) or a task in the queue.
- Integration time, APK size delta and first-frame time written to `docs/history.md` and the guide.

## Docs to update

`docs/guides/android-sdk.md`, `sdk-android/AGENTS.md`, `docs/history.md`, README (a "Used by" line once it ships).

## Out of scope

Exporting/publishing apps for non-developers (T-010, deferred by ADR 0040).
