# Playbook — a new app repository (server + Android)

How a product app built with compose-cast lives in its own repository
([ADR 0017](../decisions/0017-apps-in-own-repositories.md), [ADR 0018](../decisions/0018-distribution-like-immich.md),
[ADR 0058](../decisions/0058-app-template-is-a-plain-android-app.md)). compose-cast is pulled as a
published server image and published Android artifacts.

```
my-app/
├── server/                      # deployed on the VPS (install-server.md)
│   ├── docker-compose.yml       # from the compose-cast GitHub Release
│   ├── example.env              # committed template; the real .env (secrets) is NOT committed
│   └── data/
│       ├── brand.json
│       └── screens/<id>.json
└── android/                     # android-app.zip of the release (= distribution/android-app/)
    ├── settings.gradle.kts      # compose-cast's Maven repository
    ├── gradle/libs.versions.toml  # composecast = the server's release
    ├── app/build.gradle.kts     # applicationId, SERVER_URL (debug / release)
    ├── app/src/main/kotlin/…/MainActivity.kt   # ComposeCastFlow from the server's home screen
    └── gradlew, gradle/wrapper/ # Gradle 9.6.0, included
```

## Server

Follow [install-server.md](install-server.md) in `server/`, with `COMPOSECAST_DATA_LOCATION=./data`.
Pin `COMPOSECAST_VERSION` to the same release as the Android plugin version, and set
`JAVA_OPTS=-Xmx256m` on a small VPS (the heap otherwise grows to 75% of RAM).

- Edits in `data/` are served within ~3 s (T-042, server ≥ v0.3.0; older servers read `data/` at
  startup only: `docker compose restart server`). An invalid edit keeps the previous screens and is
  logged: `docker compose logs server`.
- Check a screen without the app: `curl localhost:8080/screens/<id>/debug` (texts after binding);
  validation errors stop startup with the file and JSON path (`docker compose logs server`).

## Android

1. Download `android-app.zip` from the [latest release](https://github.com/ljarka/compose-cast/releases/latest)
   (the SDK version is filled in) into `android/`, or copy [`distribution/android-app/`](../../distribution/android-app)
   and set `composecast` in `gradle/libs.versions.toml` to your server's release.
2. Rename: `applicationId` and `namespace` in `app/build.gradle.kts` (unique, never change the id
   after publishing), the package of `MainActivity`, `app_name` in `res/values/strings.xml`, and the
   release `SERVER_URL` (https).
3. `local.properties` with `sdk.dir=…` (gitignored) unless `ANDROID_HOME` is set, or open the
   directory in Android Studio. Then:

```bash
./gradlew installDebug                                   # emulator; server on the computer's :8080
./gradlew installDebug -PserverUrl=http://10.0.2.2:8086  # another port
./gradlew assembleRelease                                # R8 on; sign it like any Android app
```

4. Grow it with the [SDK guide](../guides/android-sdk.md): native screens next to server ones,
   host values and lists of on-device data, events, dark mode. A complete example is
   [`distribution/android-sdk-sample/`](../../distribution/android-sdk-sample) (Contacts tab = address book).
5. Optional: a Maestro flow that clicks through the screens. Maestro 2.x stores `takeScreenshot`
   files under its output directory: `maestro test --test-output-dir build/maestro <flow>.yaml`.

### Zero-code alternative (only server screens)

`android-app-no-code.zip` / [`distribution/android-app-no-code/`](../../distribution/android-app-no-code):
the `io.composecast.app` plugin + `compose-cast.properties` (name, `applicationId`, server URL,
frame colors, icon, signing; keys in [gradle-plugins/AGENTS.md](../../gradle-plugins/AGENTS.md)). The
plugin adds the app shell, so there is no Kotlin, and also no place for app code: no on-device data
and no native screens. Develop against a local server with a second file
`compose-cast.local.properties` (`app.serverUrl=http://10.0.2.2:8080`) and
`./gradlew -Pcomposecast.appConfig=compose-cast.local.properties installDebug`. Signed release
(T-044): `app.signing.storeFile` / `app.signing.keyAlias` in the properties file, passwords in
`COMPOSECAST_SIGNING_STORE_PASSWORD` / `COMPOSECAST_SIGNING_KEY_PASSWORD`; keep the keystore out of
git and backed up.

## Before a compose-cast release (or with unreleased framework changes)

Nothing in the app repository changes:

```bash
# in compose-cast: artifacts into build/maven-dry-run with the version the app asks for
# (its catalog's `composecast`, e.g. 0.17.0; the local repository is searched first), server image
./gradlew -PcomposecastVersion=0.17.0 publish :gradle-plugins:publish
docker build -f server-app/Dockerfile -t ghcr.io/ljarka/compose-cast-server:local .
# in the app: COMPOSECAST_VERSION=local in server/.env; android/:
./gradlew --init-script <compose-cast>/scripts/local-maven.init.gradle.kts installDebug
```

Anything generic that an app needs is a compose-cast feature request (ADR 0017); app-specific
behavior lives in the app's own code (ADR 0058).

## Upgrade

Bump `composecast` in `gradle/libs.versions.toml` (no-code: the plugin version in `build.gradle.kts`)
and `COMPOSECAST_VERSION` on the server together.

## Verified

2026-11-18 (T-025): the weather app ([ljarka/weather-app](https://github.com/ljarka/weather-app), 4 screens) built exactly this way —
`assembleDebug` and `assembleRelease` with no Kotlin, installed on the emulator against the local
image, Maestro flow through all screens passed.

`./scripts/verify-sdk-consumer.sh` (part of `verify.sh`) builds a copy of `distribution/android-app/`
with its own wrapper from a publish dry run (2026-12-19: the published 0.17.0 template showed
"Hello World" from the v0.17.0 server image on the emulator). `./scripts/verify-app-repository.sh` builds
exactly `distribution/android-app-no-code/` from a publish dry run (`build/maven-dry-run`); `--install` puts it on the emulator. 2026-11-12:
installed side by side with the demo, Maestro `smoke.yaml` passed on both; publishing to a local
Reposilite 3.6.6 in Docker accepted all artifacts, anonymous read 200.
