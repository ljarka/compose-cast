# T-010 — White-label app export (setup wizard)

Status: later (ADR 0040: no-code export deferred; design kept) · Roadmap: Etap 9 · Depends on: T-007 (admin panel + App Settings), T-011 (`compose-cast.properties`), SDK distribution (below) · Module: gradle-plugins, server-admin

## Scope note (2026-12-10)

ADR 0045 removed the logo from App Settings: the icon is no longer stored in the admin. Every
logo/`app-icon.png` step below is obsolete; the app repository keeps its own icon.

## Scope note (2026-11-16)

Since T-024, an app repository is the `io.composecast.app` plugin, `compose-cast.properties` and an
icon. "Export" is therefore only: generate `compose-cast.properties` and the icon set from App
Settings and download them (or a ZIP of `distribution/android-app/` with both filled in). No vendored
SDK and no template generation. Rewrite the Design below to this scope before starting.

## Update (2026-11-08)
Review point 1 is decided: **(a) published artifacts** ([ADR 0018](../decisions/0018-distribution-like-immich.md),
T-024). The export becomes the files of an app repository (Gradle files with the
`io.composecast.app` plugin, `compose-cast.properties`, icon), plus `docker-compose.yml`/`example.env`
from T-023. No vendored sources.

## Review (2026-11-07) — fix before starting
1. **The exported ZIP cannot build as described.** `app-template` depends on the project modules
   `:sdk-android` and `:protocol` (and the root build/version catalog). A ZIP of `app-template`
   alone has none of them. Decide first: (a) publish the SDKs (Maven Central/JitPack, README Etap 11)
   and make the exported project depend on `io.composecast:sdk-android:<version>`, or (b) export a
   standalone Gradle project that vendors `sdk-android` + `protocol` sources, the version catalog
   and the Gradle wrapper. (b) works without publishing infra but ships SDK sources in every app;
   (a) is the long-term answer. The server image must contain the template either way (T-009).
2. **Brand colors are not app config.** Screen content (buttons…) is colored by the server from its
   `BrandConfig`; the app only needs native frame colors (T-011). Removed the step that made
   `ScreenRegistry` (server-side) read `BuildConfig`, and `ComposeCastScreen` (SDK, has no server URL).
3. **HTTPS:** a store build only talks `https://` (T-011 enforces it), so the VPS needs TLS — added
   to README Etap 9 (reverse proxy with automatic certificates in `docker-compose.yml`).
4. Step 1 (externalise `app-template` values) moved to **T-011**; this task writes that file.
5. Auth is accounts + session (ADR 0016), not `ADMIN_PASSWORD`.

## Goal

User clicks "Export Android project" in the admin panel → downloads a configured ZIP of
`app-template` that is ready to build in Android Studio and submit to Google Play.

No APK is generated server-side — only a ready-to-build Gradle project, pre-configured for the
user's server and brand.

## Why

**Deployment model:** one VPS = one product. The user deploys compose-cast, configures their app in
the admin panel, and publishes a branded Android app. Without this export step, they still need to
edit Kotlin/Gradle files manually — this removes that barrier.

## User flow

1. Admin panel → App Settings: fill in app name, `applicationId`, server URL, BrandConfig (colors,
   logo upload).
2. Click "Export Android project".
3. Download a ZIP file: `compose-cast-app-<appname>-<date>.zip`.
4. Unzip → open in Android Studio → build → submit to Google Play.

## Design (rewritten 2026-11-25 per scope note; original vendored-SDK design removed)

### Export endpoint

```
POST /admin/api/app/export
  → 200 application/zip  (filename: compose-cast-app-<slug>-<yyyymmdd>.zip)
  → 401 if not authenticated
```

Server-side steps:
1. Read App Settings from DB via `SettingsStore` (name, applicationId, serverUrl, logo bytes).
2. Load `distribution/android-app/compose-cast.properties` from the server classpath
   (`/android-app/compose-cast.properties`, packaged into `server-app` resources).
3. Replace placeholder values in the template:
   - `app.name` → brand name (from `SettingsStore[AppKeys.NAME]`)
   - `app.applicationId` → `SettingsStore[AppKeys.APPLICATION_ID]`
   - `app.serverUrl` → `SettingsStore[AppKeys.SERVER_URL]`
   - `app.frame.primaryColor` → brand primaryColor
   - `app.frame.backgroundColor` → brand backgroundColor or secondaryColor
   - `app.icon` → `app-icon.png` when a logo is stored, else empty string
4. Build a ZIP with all files from `distribution/android-app/` (read from classpath), replacing
   `compose-cast.properties` with the filled version.
5. If logo bytes are in `SettingsStore[AppKeys.LOGO]` (Base64): decode and add `app-icon.png` to
   the ZIP.

### New files

- `server-admin/src/main/kotlin/…/AppExportService.kt` — `AppExportService(settings: SettingsStore)`
  with `fun export(out: OutputStream)`; uses `java.util.zip.ZipOutputStream`; reads classpath
  resources via `ClassLoader.getResourceAsStream("/android-app/…")`.
- `server-admin/src/test/kotlin/…/AppExportServiceTest.kt` — verifies ZIP contains a filled
  `compose-cast.properties` and that `app-icon.png` appears when a logo is set.

### Wiring (existing files touched)

- `SettingsPages.kt`: add `POST /api/app/export` route that streams `AppExportService.export()` to
  the response with `Content-Disposition: attachment`.
- `AdminPanel.kt`: no change needed if `settingsPages()` already covers `/api/app/export`.
- `server-app/build.gradle.kts` or `src/main/resources/android-app/`: copy
  `distribution/android-app/` once so it is on the classpath at runtime.


## Steps (files to touch)

1. (Done by T-011: `app-template` reads `compose-cast.properties`.) Decide SDK distribution (review
   item 1) and package the template into the server image.
2. `server-app` (or `admin-server` from T-007): `AppSettings` table (Exposed, single-row),
   `AppSettingsRepository`, REST endpoint `GET/PUT /admin/api/app/settings`.
3. `admin-server` (T-007): "App Settings" page in the admin UI (Freemarker form).
4. `admin-server`: `AppExportService` — builds the ZIP; `POST /admin/api/app/export` endpoint.
5. Test: `AppExportServiceTest` — verify the ZIP contains `compose-cast.properties` with correct
   values; verify logo is included when set.

## Acceptance criteria

- `POST /admin/api/app/export` returns a valid ZIP.
- Unzipping and running `./gradlew assembleRelease` in the unzipped project succeeds without
  editing any file (signing config aside); the exported server URL is `https://`.
- The built APK connects to the SERVER_URL from App Settings (verify with Android Studio Network
  Inspector).
- BrandConfig colors are applied (primary button color matches App Settings).
- `./scripts/verify.sh` green.

## Verification

```bash
# Export the ZIP
curl -b cookies.txt -X POST http://localhost:8080/admin/api/app/export -o app.zip   # logged-in admin

# Unzip and build
mkdir -p /tmp/app-export && unzip app.zip -d /tmp/app-export
cd /tmp/app-export && ./gradlew assembleDebug   # must succeed
```

## Docs to update

- `README.md` — tick Etap 9 checkboxes
- `docs/tasks/README.md` — mark done
- `docs/history.md` — entry for this task
- `app-template/AGENTS.md` — note that values come from compose-cast.properties

## Out of scope

- APK signing / upload to Play Store (user does this manually in Android Studio / Play Console)
- iOS app export (Etap 3 / later)
- AI brand setup (optional; add after basic export works)
- Multi-flavour builds (one export = one app)
