# T-065 — First real integration: an existing Android app embeds `sdk-android`

Status: needs design detail (owner: which app and which screen) · Roadmap: I3 (success criterion 1) · Depends on: T-061 (SDK guide + sample), T-068 (mixed apps) · Module: external repository (+ generic fixes in sdk-android, sdk-server, protocol)

## Goal

One screen of a real Android app outside this repository is served by a compose-cast server and
reaches that app's users. This is the first external use of the SDK
([ADR 0040](../decisions/0040-developers-first-and-remote-compose-showcase.md)).

## Why

Every feature so far was planned without an external user; the weather app (T-025) only proved
the zero-code path. A real app shows which SDK and screen-model gaps matter.

## Owner decision (blocking)

- Which app (candidate: one of the owner's own Android apps) and which screen: ideally one that
  changes often (a home/promo/info screen) and binds to an HTTP API the app already has.
- Where the compose-cast server runs for that app (next to its backend / a VPS).

## Design (once the owner decided)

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
