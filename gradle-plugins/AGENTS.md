# gradle-plugins — AGENTS.md

Included build (not a module of the main build) with the **`io.composecast.app`** Gradle plugin
(T-011 logic, T-024): a project with only `compose-cast.properties` (and an optional icon) becomes a
branded Android app. Included by the root `settings.gradle.kts` (`pluginManagement.includeBuild`,
skipped with `-Pcomposecast.serverOnly=true`); published as `io.composecast:gradle-plugins` + the
plugin marker `io.composecast.app:io.composecast.app.gradle.plugin`.

## Files

| File | Purpose |
|---|---|
| `ComposeCastAppPlugin.kt` | Applies `com.android.application`; reads the config; sets namespace (default = applicationId), SDK levels, applicationId, version, `resValue`s; placeholder main manifest if the project has none; icon + debug network config tasks; release https check; adds the shell |
| `ComposeCastAppConfig.kt` | Parses/validates `compose-cast.properties` (missing/invalid key → `GradleException` naming it) |
| `GenerateLauncherIconTask.kt` | `app.icon` → `mipmap-anydpi/ic_launcher.xml` (overrides the shell's) + foreground PNG per density, fit into the 72dp safe zone |
| `GenerateDebugNetworkConfigTask.kt` | Debug variants: `xml/composecast_network_security_config.xml` allowing cleartext to local dev hosts; `allowAllHosts` (Preview app, all variants): cleartext everywhere |
| `src/test/.../ComposeCastAppConfigTest.kt` | Unit tests of the properties parsing (signing keys, T-044); run by `verify.sh` as `./gradlew -p gradle-plugins test` |
| `build.gradle.kts` | `java-gradle-plugin`, `implementation(libs.android.gradle)` (AGP comes with the plugin), version resource, publishing (mirrors the root block) |

## `compose-cast.properties`

| Key | Becomes |
|---|---|
| `app.name` | `resValue string app_name` |
| `app.applicationId` | `applicationId` (and `namespace` unless the project sets one) |
| `app.versionCode`, `app.versionName` (optional) | default `1`, `1.0` |
| `app.serverUrl` | `resValue string composecast_server_url`; non-debug variants: `check<Variant>ComposeCastConfig` before `pre<Variant>Build` fails unless `https://` |
| `app.frame.primaryColor`, `app.frame.backgroundColor` | `resValue color composecast_frame_primary` / `composecast_frame_background` |
| `app.preview` (optional, `true`/`false`) | **Only the compose-cast Preview app** (T-045): `resValue bool composecast_preview`; `app.serverUrl` becomes optional; every build type gets the generated network config with plain HTTP to any host (`GenerateDebugNetworkConfigTask.allowAllHosts`); no https check |
| `app.icon`, `app.icon.backgroundColor` (optional) | generated launcher icon; background default = frame primary |
| `app.signing.storeFile`, `app.signing.keyAlias` (optional, both or none) | signing config `composecastRelease` on the `release` build type (T-044); keystore path relative to the file. Passwords: env `COMPOSECAST_SIGNING_STORE_PASSWORD` / `COMPOSECAST_SIGNING_KEY_PASSWORD` or `-Pcomposecast.signing.storePassword` / `keyPassword`; missing → `check<Variant>ComposeCastConfig` fails release builds only. Password keys in the file are rejected |

File: `compose-cast.properties` in the project dir, or `-Pcomposecast.appConfig=<path>` (relative
to the root project). The resource names are the contract with `app-shell` (see its AGENTS.md).

## Decisions

- **Shell dependency:** `project(":app-shell")` when the build has that project (this repository),
  else `io.composecast:app-shell:<plugin version>` (version from a generated `plugin.properties`).
- **Authoring chat (T-079, ADR 0047/0048):** with `app.preview=true` the plugin also adds
  `app-authoring` (same project-or-artifact rule) and sets `compileSdkMinor = 1` (A2UI alpha03
  needs Android 37.1 APIs). Branded apps get neither; `verify-app-repository.sh` checks their dex.
  Plugin and shell are always released together in one version.
- **Kotlin:** compiled with the catalog's Kotlin but `apiVersion`/`languageVersion` 2.0, because
  the plugin runs on Gradle's embedded (older) Kotlin stdlib. JVM 17 bytecode (AGP 9 minimum).
- **AGP on the classpath twice in this repository** (root `apply false` + the plugin's dependency):
  same version from the catalog, works; keep them equal.
- Validation at configuration time, except the https rule (only when a non-debug variant builds),
  so debug builds keep working with a local http server.

## Verify

```bash
./gradlew :app-template:assembleDebug                 # through the plugin (included build)
./scripts/verify-app-repository.sh [--install]        # publish dry run + distribution/android-app-no-code build
./gradlew -p gradle-plugins test                      # plugin unit tests
```
