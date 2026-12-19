# 0058 — The app template is a plain Android app with the SDK

- Status: Accepted (2026-12-19, owner)
- Date: 2026-12-19
- Amends: [0017](0017-apps-in-own-repositories.md) and [0018](0018-distribution-like-immich.md) (the
  Android part of an app repository); relates to [0040](0040-developers-first-and-remote-compose-showcase.md)
  (developers first), [0035](0035-android-sdk-public-api.md) (public SDK)

## Context

`distribution/android-app/` was the starting point README tells developers to copy: one Gradle
plugin (`io.composecast.app`) and one properties file, **no Kotlin**. The plugin adds the app shell
(`app-shell`, its own launcher activity). For the owner's address book this turned out to be the
wrong start: an app with on-device data (ADR 0057) needs its own code (`setList`, events), and the
shell has no place for it. The template also had problems of its own: no Gradle wrapper (the
playbook said to copy one from compose-cast), a plugin version pinned at `0.1.0` while releases had
reached 0.17.0, and no app classes, which surprised a developer who copied it. Owner, 2026-12-19:
"the template should be the simplest Hello World Android app with the latest SDK", as a **plain
Android project** (not the plugin with an optional shell).

## Decision

1. **`distribution/android-app/`** is a standard Android project, the way Android Studio makes one:
   `settings.gradle.kts`, a version catalog, `app/` with AGP + the Compose compiler plugin,
   `io.composecast:sdk-android`, and one `MainActivity` that shows the server's home screen
   (`/brand` `homeScreen`, else `main`) with `ComposeCastFlow`. It has its own Gradle wrapper
   (9.6.0). The server URL is a `BuildConfig` field (debug `http://10.0.2.2:8080`, overridable with `-PserverUrl`; release https), and R8 is on
   in release. Its README says what to rename.
2. The no-code variant moves to **`distribution/android-app-no-code/`** (plugin + properties +
   shell, unchanged in function). It now has a wrapper too. It remains for apps that are only
   server screens.
3. **Versions never go stale in downloads:** the Release workflow attaches `android-app.zip` and
   `android-app-no-code.zip` with the release's version filled in (`scripts/package-app-templates.sh`).
   Copies in the repository carry the latest version at commit time; the verify scripts rewrite it
   to the dry run.
4. **Verified like a user uses it:** `verify-sdk-consumer.sh` copies the template and builds debug +
   release with the template's **own** `./gradlew`. `verify-app-repository.sh` does the same for the
   no-code template. Neither template may use the other's mechanism (plugin/shell check).

## Consequences

- The README's "an Android app is no Kotlin" is no longer the main path. The main path is a small
  Kotlin app; the zero-code app is the alternative.
- App name, `applicationId` and signing are configured in `app/build.gradle.kts` like any Android
  app (no `compose-cast.properties` in this template).
- Two templates to keep building; both are in `verify.sh`.

## How to verify it still holds

- `./scripts/verify-sdk-consumer.sh` (sample + `android-app` with its own wrapper),
  `./scripts/verify-app-repository.sh` (`android-app-no-code`).
- `./scripts/package-app-templates.sh <version> <dir>`: both zips, with the version filled in.
