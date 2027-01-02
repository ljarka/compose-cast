# History

What was done, in order, and where the reasoning lives. Numbers are the order of work — not the
README roadmap's "Etap" numbers.

1. **Initial state** (up to `64c58d1`): JSON `ScreenModel` + hand-written renderer, RC unused,
   Android never compiled → [ADR 0001](decisions/0001-remote-compose-wire-format.md).
2. **Server emits RC** (`2c92957`): `RemoteComposeRenderer`, binary `/screens/{id}`, `/debug`,
   build-time validation. `adc933d`: debug-only cleartext HTTP for the emulator (targetSdk ≥ 28
   blocks cleartext).
3. **App plays RC** (`acb2cbf`): `sdk-android` on `RemoteComposePlayer`, JSON renderer deleted,
   `expectSuccess = true`, back stack. Embedded images, units, `height` workaround
   ([0003](decisions/0003-embed-images-server-side.md), [0004](decisions/0004-units-dp-and-sp.md)).
4. **Handoff docs** (`9c75da7`).
5. **Cleanup** (`bbc76bb`): legacy JSON models removed, Android build + lint in CI.
6. **AGP 9.5.1 / Gradle 9.6.0** (`0166b43`): built-in Kotlin, no `kotlin-android` plugin.
7. **Screenshot tests** (`55190ca`): `compat-tests` → [ADR 0006](decisions/0006-screenshot-tests-as-goldens.md).
8. **Dependency refresh** (`6da87ff`): Compose BOM, Kotlin 2.4.21, Ktor 3.6.1, compileSdk 37 /
   targetSdk 36. Material3 TopAppBar shorter under Robolectric; RC content pixel-identical.
9. **Vision & roadmap** (`7623147`): DivKit-style framework on RC.
10. **RC alpha20 → alpha23**: units rewritten for the new density semantics (ADR 0004 table);
    screenshots unchanged with the fix, 42% diff without it.
11. **New goals** (owner): Android + iOS, admin panel, easy backend, components bound to external
    APIs, sample apps; documentation restructured for agents
    ([0007](decisions/0007-ios-strategy-spike.md), [0008](decisions/0008-server-side-data-sources.md),
    [0009](decisions/0009-documentation-for-agents.md)).
12. **Agent tooling** ([0010](decisions/0010-executable-rules-verify-tasks.md)):
    `scripts/check-architecture.sh` (8 rules), `scripts/verify.sh` (CI runs it), playbooks,
    task queue `docs/tasks/` with T-001…T-006.
13. **Cold-read test #1** (2026-11-07, [playbook](playbooks/cold-read-test.md)): a fresh agent found
    T-001 unaided, confidence 8/10. Fixed: `verify.sh` Android SDK fallback (failed in a fresh
    worktree), DoD vs "commit only when asked", T-001 wire grammar (raw `open_url`/`custom`, param
    order, 4000-char RC limit), `api(protocol)` in `sdk-android`, no `Action.Unknown` (decode → null,
    keeps T-002 JSON strict), demo `actions` screen for device checks, single `ready` status,
    tap-by-text in the emulator playbook, README Etap 2 order.
14. **Roadmap expansion** (`d9716a7`, `e2299f1`): full Etap 0–12 roadmap in README (DivKit mapping
    table, two app milestones, admin panel, iOS, data sources); Etap 12 Experimentation (A/B
    testing, feature flags, gradual rollout) added; admin panel governance (change history,
    rollback, screen variants) added to Etap 8.
15. **RC knowledge gap fixed**: `fontSize()` = 14sp assumption documented in
    `docs/remote-compose.md` (item 7) — silent failure risk on RC upgrades.
    Admin panel task stub added (`docs/tasks/T-007-admin-panel.md`).
16. **T-001 typed actions** ([task](tasks/T-001-typed-actions.md)): `Action` + `ActionCodec` in
    `protocol`, DSL/renderer/SDK/app migrated, demo `actions` screen + golden, Android client
    logging fixed (SLF4J had no binding).
17. **T-002 screen model** ([task](tasks/T-002-screen-model-json.md),
    [ADR 0015](decisions/0015-screen-model-is-the-product.md)): `ScreenDefinition`/`Component` +
    `ScreenJson` + validation in `protocol` (not `sdk-server`, per ADR 0011); DSL builds it,
    renderer renders it, `screensFrom(dir)` loads `<id>.json`; JSON copy of the demo screens
    renders byte-identical documents. CLAUDE.md rule table fixed to match `check-architecture.sh`.
18. **Review after T-002** (2026-11-07): server logged nothing (no SLF4J provider → logback +
    CallLogging + StatusPages JSON 500); registry built before startup (was lazy → invalid screens
    surfaced on the first request, not at start); `PORT` / `COMPOSECAST_DATA_DIR` env config and
    `examples/demo` data dir (JSON screens + brand, served without Kotlin); app: `OpenUrl` without a
    handler no longer crashes, 404 vs unreachable error + Retry (`ComposeCastHttpException` in the
    SDK); CLAUDE.md now imports AGENTS.md (the copy had drifted). Review notes for T-003 (swappable
    registry, image cache TTL/size limit, URL encoding) and T-007 (ADR 0011–0014 inconsistencies).
19. **T-008 local state spike added**: official RC docs (`developer.android.com`) confirmed
    `RemoteStateLayout`, `RemoteCollapsibleRow/Column`, `rememberMutableRemoteInt` exist.
    Unknown whether these are accessible from procedural `remote-creation-core` API (JVM).
    T-008 spike task added to investigate. T-007 admin panel explicitly scoped to static
    documents until T-008 resolves. Official component catalog added to
    `docs/remote-compose.md`.
20. **T-008 answered from sources + queue reprioritized** (2026-11-07): the RC state API
    (`remoteInteger`, `setValue` in `onClick`, `StateLayout`, `CollapsibleRow/Column`) is in the
    procedural alpha23 DSL we already use (docs/remote-compose.md); T-008 is now a PoC. Owner
    approved order: T-003 → T-009 Docker (new) → T-006 design → T-008 → Milestone 1 → T-004.
21. **ktlint** (2026-11-07): Spotless + ktlint 1.7 for all `*.kt`/`*.gradle.kts` from the root
    build (works with AGP 9 built-in Kotlin), rules in `.editorconfig` (`intellij_idea` style,
    120 columns, `@Composable` PascalCase); one formatting-only commit; `spotlessCheck` in
    `verify.sh`; CI badge. Why it was missed: the roadmap item had no task, and agents only take
    work from the queue → `check-docs.sh` now fails on open items in ✅/⏳ Etaps without `T-NNN`.
22. **`protocol` cleanup** (2026-11-07): removed never-used `BrandTokens`, `Variables`,
    `Headers.BRAND_ETAG` (placeholders from the initial structure). `protocol` keeps what server
    and app must share (`Action`/`ActionCodec`, `Headers`, `BrandConfig`) plus the screen model.
    Theming (README Etap 7) will design its tokens when it is implemented.
23. **T-003 per-request rendering** ([task](tasks/T-003-per-request-rendering.md)): params as query
    parameters (not path patterns: ids name `<id>.json`), `dynamicScreen` + `RenderContext`,
    ETag/304 end to end (server hash of bytes, SDK in-memory revalidation), swappable `LiveScreens`,
    thread-safe image cache with failure TTL, image URL scheme/size limits, app back stack with
    params; demo `echo` screen. Etap 2 complete.
24. **RC release watch**: `scripts/check-rc-release.sh` + weekly CI workflow (failed run = new RC
    release → release notes + upgrade playbook); linked from AGENTS.md and docs/remote-compose.md.
25. **Review of STATUS.md / T-010 / Etap 8–9** (2026-11-07): owner's SQLite decision recorded as
    [ADR 0016](decisions/0016-admin-storage-sqlite.md) (supersedes 0011/0014; screen JSON format and
    files mode kept; accounts instead of `ADMIN_PASSWORD`); T-010 fixed (exported ZIP could not build
    without SDK distribution, brand colors are server-side, HTTPS needed) and its step 1 split into
    T-011; Etap 8 preview aligned with ADR 0013; `docs/STATUS.md` now generated by
    `scripts/gen-status.sh` and checked by `check-docs.sh` (it was stale within an hour).
26. **Component coverage plan** (2026-11-07, owner: support every component Remote Compose can
    express): full procedural catalog of RC alpha23 (`RcScope`, `Modifier`, layout managers,
    View player `setCustomSupport`) recorded in `docs/remote-compose.md`; found no text-input op
    (→ native views via `Custom`, T-021). Tasks T-012…T-022 added; T-012/T-013 queued before
    Milestone 1, the rest after T-004; README Etap 5/10 boxes reference them.
27. **T-009 Docker** (2026-11-08): `server-app/Dockerfile` (temurin 21 JRE Alpine, non-root, busybox
    `wget` healthcheck, multi-arch with the build stage on `$BUILDPLATFORM`, 236 MB),
    `docker-compose.yml`, `verify.sh --docker` + CI job; server-only Gradle build
    (`-Pcomposecast.serverOnly=true`). Gotcha: Gradle-cache jars are 0600 → unreadable for the
    non-root user. Verified on the emulator (JSON edit + restart). Owner direction: apps live in their
    own repositories with no framework code changes →
    [ADR 0017](decisions/0017-apps-in-own-repositories.md), T-023; T-006 must be declarative.
    Committed `7405b52`.
28. **Distribution like Immich** (2026-11-08, owner: option (a), "similar like Immich"):
    [ADR 0018](decisions/0018-distribution-like-immich.md) — server installed from GitHub Release
    assets (`docker-compose.yml` + `example.env`), image on GHCR with `release`/`vX.Y.Z`/`main` tags,
    optional Caddy HTTPS profile; Android `protocol`/`sdk-android`/`app-shell` + Gradle plugin
    `io.composecast.app` on Maven Central so app repositories have no Kotlin. T-023 (server) and
    T-024 (Android) specified; T-010 export simplified.
29. **T-006 designed** (2026-11-08): data sources + bindings as part of the screen model (`params`,
    `data`, `lookups`, `error`, `repeat` over arrays or zipped parallel arrays, `{{path | filter}}`,
    `{{secret.X}}` = `COMPOSECAST_SECRET_X` only in source URLs/headers); binding is a model-to-model
    step, renderer unchanged; ADR 0008 accepted. Owner: Immich model confirmed, and everything
    app-specific must be editable in the admin panel (ADR 0017 rule 4). T-012's planned ADR
    renumbered 0017 → 0019 (0017/0018 taken).
30. **Self-hosted Maven repository** (2026-11-08, owner): apps stay branded, one repository each
    (Immich = backend model only); Android artifacts go to **Reposilite on the VPS** behind a
    Cloudflare Tunnel instead of Maven Central → [ADR 0019](decisions/0019-self-hosted-maven-reposilite.md)
    (supersedes that part of 0018), playbook `maven-repository.md`, T-024 updated. T-012's planned
    ADR renumbered again → 0020.
31. **CI `docker` job fixed** (2026-11-08): the first two runs failed because the Gradle wrapper
    inside the image build downloads Gradle from GitHub Releases, which returned 504 for every
    release asset (the `build` job passed thanks to the Actions cache). Reproduced in Linux
    Docker-in-Docker; the build stage now uses the `gradle:9.6.0-jdk21-noble` image (version checked
    against the wrapper). Found on the way: macOS `._*.json` files in a screens folder crashed
    startup → `screensFrom` skips hidden files.
32. **T-006 data sources** ([task](tasks/T-006-data-sources.md), [ADR 0008](decisions/0008-server-side-data-sources.md)):
    `params`, `data`, `lookups`, `error`, `repeat` (arrays or zipped parallel arrays) and
    `{{path | filter}}` templates in the screen model; `sdk-server` fetches in parallel with a
    per-URL cache (failures 10 s), binds model-to-model (renderer unchanged), 502 or `error`
    components on failure, secrets only from `COMPOSECAST_SECRET_*` and masked in logs. Demo `data`
    screen on live Open-Meteo, goldens with fixtures (`c6b0b3a`). Device check 2026-11-11 against the
    Docker image: live data, params navigation, back stack, cache + 304, error state. Etap 4 done;
    T-008 local state PoC is next.
33. **T-008 local state PoC (`Component.Expandable`)** ([task](tasks/T-008-local-state-spike.md)):
    `Component.Expandable(title, content, expanded = false)` in `protocol` (`@SerialName("expandable")`,
    validation, template bindings), `expandable(title, expanded) { … }` in `ScreenDsl`, rendered in
    `RemoteComposeRenderer` with `remoteInteger(0)` + `Box`-wrapped `StateLayout` + `Modifier.onClick { setValue(state, next) }`.
    Verified three alpha23 `StateLayout` behaviors in `remote-core` sources and on the emulator
    (recorded in `docs/remote-compose.md`): (1) `StateLayout` reads its state id only in `paint()`,
    so child `0` is always measured/painted on frame 1 (emit the initial branch at index `0`);
    (2) `StateLayout.paint()` does not execute direct `ComponentData` children (declare
    `remoteInteger(0)` before `StateLayout`); (3) `StateLayout.paint()` forgets `context.translate(mX, mY)`
    (wrap `StateLayout` in a `Box`). Added to the `onboarding` demo screen (both expanded and
    collapsed instances), golden re-recorded and emulator-verified (toggles locally with zero HTTP
    requests). Clarified in README/queue that the Milestone 1 weather app is an external example in
    its own repository, not part of this project (`0cc6cae`). T-011 is next.
34. **T-011 `app-template` configurable without code** ([task](tasks/T-011-app-template-config.md)).
    First version `ba52457` (properties → `BuildConfig`/`app_name`, release https check by task name),
    completed in `dc64663` (two sessions worked T-011 in parallel; the second replaced the first):
    `app-template/compose-cast.properties` (or `-Pcomposecast.appConfig=<path>`) sets name,
    `applicationId`, server URL, frame colors and an optional launcher icon; `build.gradle.kts`
    reads it with a self-contained `ComposeCastAppConfig` (missing/invalid key → build error naming
    it) and `GenerateLauncherIconTask` (adaptive icon, PNG per density, via
    `variant.sources.res.addGeneratedSourceDirectory`), both meant to move unchanged into the T-024
    plugin. Release variants fail before `pre<Variant>Build` unless `app.serverUrl` is `https://`.
    `MainActivity` uses `BuildConfig.SERVER_URL` and a frame color scheme (top app bar, status bar
    icon style via `enableEdgeToEdge`, window/splash background). New default adaptive icon. Verified
    on the emulator: demo and a second config (other id, amber frame, custom icon) installed side by
    side. T-023 is next.
35. **Maestro for UI clicking** (owner, 2026-11-12): emulator interaction uses Maestro (2.12.1)
    instead of hand-rolled `adb` taps; RC-rendered buttons are found by text. First flow
    `app-template/maestro/smoke.yaml` (launch → "Get started" → back) passes on the emulator (`dc64663`);
    [playbook](playbooks/verify-on-emulator.md) updated.
36. **T-023 server distribution like Immich** ([task](tasks/T-023-app-repositories.md),
    [playbook](playbooks/install-server.md)): `distribution/docker-compose.yml` (published image
    `ghcr.io/ljarka/compose-cast-server:${COMPOSECAST_VERSION:-release}`, read-only data dir, `.env`
    into the container for `COMPOSECAST_SECRET_*`, `https` profile = Caddy 2.10.2 `reverse-proxy`)
    and `distribution/example.env`; `.github/workflows/release.yml` (main → `:main`, release →
    `:<tag>` + `:release` + both files as release assets). No fixed project/container names, so
    several apps fit on one host. `verify.sh --docker` installs the distribution files into an empty
    directory against the built image. HTTPS verified locally with Caddy's internal CA
    (`COMPOSECAST_DOMAIN=localhost`: certificate obtained, http → 308 https, server on 127.0.0.1
    only). Open owner actions: make the GHCR package public, first (non-pre-)release, VPS check.
    T-024 is next (`2df0dc0`).
37. **T-024 Android artifacts + `io.composecast.app` plugin** ([task](tasks/T-024-android-artifacts.md),
    [playbook](playbooks/new-app-repository.md)): new library `app-shell` (the former `MainActivity`
    as `io.composecast.shell.ComposeCastActivity`, manifest, theme, default icon; per-app values are
    resources the app overrides: `composecast_server_url`, `composecast_frame_*`, `app_name`);
    included build `gradle-plugins/` with `io.composecast.app` (T-011 config code moved there; applies
    AGP, sets ids/versions/`resValue`s, placeholder manifest, icon, debug-only cleartext network
    config, non-debug https check, adds the shell: project in this repo, else
    `io.composecast:app-shell:<plugin version>`). `app-template` = `build.gradle.kts` with only the
    plugin + `compose-cast.properties`. `protocol`, `sdk-android`, `app-shell` and the plugin publish
    with `maven-publish` (group `io.composecast`, `-PcomposecastVersion`, dry run to
    `build/maven-dry-run`, Reposilite via `-PcomposecastMavenUrl` + credentials; http only for
    localhost). `distribution/android-app/` is the app repository template;
    `scripts/verify-app-repository.sh` (in `verify.sh`) builds it from the dry run. Release workflow
    job `maven` (skipped until `COMPOSECAST_MAVEN_URL` is set). Verified: demo and the template app
    installed side by side, Maestro smoke on both; local Reposilite 3.6.6 accepted every artifact.
    T-012 is next (`51aa515`).
38. **T-012 layout containers and modifiers** ([task](tasks/T-012-layout-containers.md),
    [ADR 0020](decisions/0020-component-tree-and-modifiers.md)): `Component.Column/Row/Box`
    (alignment, arrangement incl. spaceBetween/Around/Evenly, `spacing`) and a `modifier` on every
    component (`padding`, `width`/`height` dp|fill|wrap, `weight`, `background`, `cornerRadius` or
    `shape: circle`, `border`, `action`) as an unordered box model; validation with JSON paths
    (weight placement, depth 32, colors, sizes); bindings walk containers and `modifier.action`.
    Renderer: `renderChildren` + `Slot` (parent axis, scope-captured `weight`), `boxModel()` chain.
    RC alpha23 facts recorded (docs/remote-compose.md #9–12): paddings summed + inside the size,
    `CircleShape` clip dropped (oversized rounded radius instead), clickable containers merge their
    texts for accessibility, `Fit` images letterbox. Demo screen `layouts` (DSL + JSON, byte-identical),
    golden reviewed, `main` golden re-recorded (new button); emulator: Maestro `layouts.yaml` taps a
    whole card (navigate) and another (custom → snackbar). Found during a picsum.photos outage:
    images are fetched one by one at startup (15 s timeout each), so every extra image URL can delay
    the healthcheck — the demo reuses one URL; parallel prefetch is a possible follow-up. T-013 is next
    (`a444bf4`).
39. **Owner infrastructure** (2026-11-12): GHCR package `compose-cast-server` is public by inheriting the
    repository's visibility (no manual step; docs corrected). Reposilite at `https://maven.jarka.club`
    (`releases` public, redeployment off, `snapshots`/`private` private, `ci` token with `/releases rw`,
    bootstrap token removed), GitHub secrets + `COMPOSECAST_MAVEN_URL` set; `distribution/android-app`
    points at it. Playbook gained the Configuration-tab/Submit, re-`route-add` and security notes.
40. **T-013 text/image options, Icon, Divider, Card, button variants** ([task](tasks/T-013-text-image-styling.md)):
    `Component.Text` gained `color`, `fontWeight`, `fontSize`, `textAlign`, `maxLines`, `overflow`,
    `marquee`; `Component.Image` gained `contentScale`, `alpha`, `aspectRatio`; added
    `Component.Icon`, `Component.Divider`, `Component.Card` (16 dp padding, 12 dp corner radius,
    surface background) and `Component.Button` `variant` (`filled | outlined | text`) + leading
    `icon`. Validation + bindings updated across `protocol` and `sdk-server`. RC alpha23 facts
    recorded (`docs/remote-compose.md` #13–14): `Modifier.marquee` needs `velocity > 0`, `Icon`
    has no tint. Updated `layouts` cards to `ContentScale.Crop`, added `components` demo screen
    (DSL + JSON, byte-identical) and `components.png` golden screenshot (`b75647f`). T-004 is next.
41. **T-004 version negotiation** ([task](tasks/T-004-version-negotiation.md),
    [ADR 0021](decisions/0021-version-negotiation.md)): `Headers.RC_API_LEVEL` / `RC_PROFILES` and
    `UpgradeRequiredResponse` in `protocol`; `ComposeCastClient` sends `CoreDocument.DOCUMENT_API_LEVEL`
    and `RcProfiles.PROFILE_ANDROIDX` on every screen fetch and throws
    `ComposeCastUpgradeRequiredException` on HTTP 426 (`app-shell` shows `"Please update the app to
    continue."`). `RemoteComposeRenderer` and `ScreenRegistry` render at `min(client, server)` and
    cache static screens per `(id, level, profiles)`; verified in alpha23 that `DOC_DENSITY_BEHAVIOR`
    requires API level 8+, so `MIN_API_LEVEL = 8` and levels < 8 (or unsupported ops) return `426`
    with `minApiLevel` (`da06bdd`). T-014 is next.
42. **T-014 scrolling, Flow, galleries, grids** ([task](tasks/T-014-scroll-flow-gallery.md)):
    added `Modifier.scroll` (`ScrollDirection.Vertical | Horizontal`), `Component.Flow`
    (`maxItemsInEachRow`, `maxLines`), `Component.Grid` (equal-width `weight(1f)` rows with
    trailing `Spacer` padding on partial rows), and `gallery` DSL helper (`row` + horizontal
    scroll). Discovered that `LAYOUT_FLOW` (240) in RC alpha23 requires
    `PROFILE_ANDROIDX or PROFILE_EXPERIMENTAL` (`513`) in both renderer and client
    (`docs/remote-compose.md` #15). Added `collections` demo screen (DSL + JSON, byte-identical)
    and `collections.png` golden screenshot (`70e3329`). T-015 is next.
43. **T-015 adaptive layouts** ([task](tasks/T-015-adaptive-layouts.md)):
    added `Component.FitBox`, `collapsible` flag on `Row`/`Column`, `Modifier.collapsePriority`,
    `minWidth`/`maxWidth`/`minHeight`/`maxHeight` (`widthIn`/`heightIn`), and `fillFraction`
    (`fillMaxWidth(fraction)`). Verified `FitBoxLayout` and `CollapsiblePriority` rules in RC
    alpha23 (`docs/remote-compose.md` #16). Added `adaptive` demo screen (DSL + JSON,
    byte-identical) and two golden screenshots (`adaptive-phone.png` and `adaptive-tablet.png`,
    both reviewed). (`532da5c`) T-016 is next.
44. **T-016 accessibility semantics** ([task](tasks/T-016-accessibility.md)):
    added `Semantics` and `SemanticsRole` on `Modifier.semantics` (`description`, `role`,
    `stateDescription`, `hidden`, `enabled`), bindable `description`/`stateDescription` in `Binder`,
    and `ScreenDefinition.warnings()` surfaced in `/screens/{id}/debug` (clickable images/icons
    without `alt` or `semantics.description`). `RemoteComposeRenderer` emits `CoreSemantics`
    automatically for buttons (`Role.BUTTON`, `clickable = true`) and clickable containers, respects
    `hidden = true` via `Mode.CLEAR_AND_SET` and `contentDescription = null`, and records alpha23
    `AccessibleComponent.Role` values (`docs/remote-compose.md` #17) (`bd3cd2c`). T-018 is next.
45. **iOS dropped** (owner, 2026-11-16): compose-cast is Android only; ADR 0007 superseded by
    [0022](decisions/0022-android-only.md), T-005 dropped, iOS removed from the README roadmap.
46. **Project review, re-prioritization** (owner, 2026-11-16): new tasks T-025 (Milestone 1
    weather app + measurements), T-026 (image SSRF hardening), T-027 (SDK-loaded images), T-028
    (offline disk cache). Queue reordered (real apps first; T-019/T-020/T-022 `later`), MVP cut
    note in T-007, reduced scope note in T-010, risk note in ADR 0002, README fixes (modules,
    version negotiation done, Etap 12 → Later).
47. **Admin panel is the product core** (owner, 2026-11-16): T-007 MVP moved right after Milestone 1,
    new T-029 visual editor for non-developers; README vision updated.
48. **Git rule changed** (owner, 2026-11-16): agents commit verified work themselves; push only on request.
49. **Self-hosted only** (owner, 2026-11-16): everyone runs their own server and admin panel; no multi-tenant service (README principle 5, T-007 out of scope).
50. **New feature tasks and module structure** (owner, 2026-11-16): T-030…T-038 (templates, data source
    wizard, live preview, AI assistant, forms, Supabase app auth, push, analytics, feature flags/A-B),
    T-039 (split large files); [ADR 0023](decisions/0023-module-structure.md): one feature = one module
    with its own `AGENTS.md` (≤150 lines), rules R9/R10 in `check-architecture.sh`.
51. **T-026 image fetch hardening**: `HttpImageLoader` rejects hosts resolving to private addresses
    and checks every redirect hop (≤ 3); opt-out `COMPOSECAST_ALLOW_PRIVATE_IMAGE_HOSTS`
    ([ADR 0003](decisions/0003-embed-images-server-side.md) consequence).
52. **T-039 large files split** (pure refactor, documents byte-identical): RC creation code in the
    `sdk-server` package `render/` (rule R1 + [ADR 0002](decisions/0002-confine-restricted-remote-compose-api.md)
    amended to the package), `protocol` screen model in `Screen`/`ScreenValidation`/`Component`/
    `ComponentOptions`, demo screens one file each, JSON format reference → `docs/screen-json-format.md`.
54. **T-043 app bar loading title** (`ComposeCastActivity`): top bar falls back to `app_name` instead of the raw screen id while loading or on error — the "main" flash spotted in T-025 is gone.
53. **T-025 weather app prepared locally** (waits for the owner's release): `../weather-app` with 4
    JSON screens on Open-Meteo, Android app without Kotlin built against a publish dry run
    (`scripts/local-maven.init.gradle.kts`), Maestro on the emulator, measurements in the README
    (Performance); gaps → T-040…T-044; `JAVA_OPTS` documented after the heap-growth measurement.
55. **Release `v0.1.0`** (T-025): GitHub Release via `gh` (now available, AGENTS.md); server image on
    GHCR (public), Android artifacts `0.1.0` on `maven.jarka.club` after `COMPOSECAST_MAVEN_URL` moved
    from a secret to a repository variable. The weather app builds and runs on it (Maestro green).
56. **T-040 brand theme colors**: `BrandConfig.surfaceColor`, `textColor`, `outlineColor` replace the
    fixed purple-tinted defaults of card/expandable/text/divider; unset = byte-identical documents.
    New golden `brand-colors.png`. Note: `server-app` decodes `brand.json` strictly.
57. **T-041 lookups by two values**: filter `append:` and path filter arguments (`append:h.is_day`,
    `default:w.other`); the weather app's hourly list shows 🌙 at night (branch `next`, after the
    next release).
58. **Release `v0.2.0`** (T-040 brand colors, T-041 `append` + path arguments); the weather app
    moved to it (`surfaceColor`, night icons).
59. **T-042 data dir reload**: `DataDirReloader` polls `data/` every 2 s and swaps reloaded screens
    into `LiveScreens`; invalid edits keep the previous screens. `COMPOSECAST_RELOAD=false` opts out.
60. **T-044 release signing**: `app.signing.storeFile` / `keyAlias` in `compose-cast.properties`,
    passwords from env/Gradle properties only; signed `assembleRelease` without Kotlin. First unit
    tests of `gradle-plugins`, now part of `verify.sh`. All gaps from the weather app are closed.
61. **Project constitution** (`specs/`: mission, tech stack, roadmap; owner interview 2026-11-23):
    primary user = non-developer app owner; success = a non-developer ships an app without Android
    Studio, first screen in < 30 min. `specs/` is the source of truth for the plan; the old README
    Etap checklist moved to `docs/feature-checklist.md` (scripts follow). ADR 0024 (generic Preview
    app), ADR 0025 (owner's app built by GitHub Actions). Queue reordered; T-045, T-046 added;
    T-007 rewritten as steps A1–A5.
62. **T-007 A1 — `server-store` + admin mode**: SQLite via Exposed 1.6 (`screens` with draft/live,
    append-only `screen_history`, `app_settings`); `COMPOSECAST_MODE=admin` imports the data dir
    once (one transaction) and serves from the database — byte-identical to files mode.
    `7ea7fae`: the Dockerfile never copied `server-store` (image build failed); architecture rule
    R11 now checks it.
63. **T-007 A2 — login and roles**: new module `server-admin` (Ktor + Freemarker) at `/admin`;
    `users` + `sessions` in `server-store`; bcrypt, session tokens stored hashed, cookie
    `Secure; HttpOnly; SameSite=Strict` (the CSRF protection); first admin from
    `COMPOSECAST_ADMIN_EMAIL`/`_PASSWORD` (startup fails without them while there is no account);
    a viewer gets 403 on every mutating route (checked over the whole routing tree).
64. **T-007 A3 — screen list, JSON editor, drafts**: `/admin/screens` (status live/draft/
    unpublished), editor with HTMX 2.0.11 validation while typing (`ScreenJson.check`: the same
    `problems()` as file loading, with JSON paths), create screen, save draft (valid only, canonical);
    a draft never changes what apps get (tested through `GET /screens/main`).
65. **T-007 A4 — publish, history, rollback**: "Publish" makes the editor's text live without a
    restart; the registry is built with the change before anything is written (an unset secret
    → error, nothing changed); history per screen with read-only old versions; rollback = a new
    history row with the old JSON (keeps a pending draft) and restores the old bytes.
66. **T-007 A5 — app settings, admin mode in Docker (T-007 done)**: `/admin/settings` (app name,
    applicationId, server URL, brand colors with field-named errors, logo); saving rebuilds every
    screen first. Image user fixed at UID 1000 owning `/data`, production volume writable, admin
    mode refuses a read-only data dir with the `chown` fix; install playbook + `example.env` cover
    admin mode; `verify.sh --docker` logs in to admin mode.
67. **T-045 B1 — the compose-cast Preview app**: module `app-preview` (`app.preview=true` in the
    plugin: server optional, http everywhere); the shell takes the server from a
    `composecast://connect` link (alias enabled only in the Preview app) or a typed address and
    remembers it; `GET /connect` on the server is the QR target (`intent://` to the app, APK as
    fallback) — ADR 0026. Release job `preview-apk` signs it with secrets (owner sets them).
    Emulator: connect link → demo `main`; only the Preview app handles the link; branded demo app
    smoke flow still passes.
68. **T-045 B2 — draft preview**: "Preview on phone" in the editor → `__preview-<128-bit>` screen
    (in memory, 30 min, live brand, nothing saved) + an SVG QR of `/connect?screen=…`; the Preview
    app opens it on top of `main` — ADR 0027 (amends 0013). Emulator: draft visible while apps
    still get the live screen; rotation, back and a second scan with the app open work.
69. **T-029 C1 — visual editor technology** (owner): HTMX with the editor state on the server
    (the stored draft), property forms generated from the model's `SerialDescriptor`s — ADR 0028.
    T-045 B3 waits for the owner (fresh VPS, signing secrets).
70. **T-029 C2 — component tree + generated property forms**: `/admin/screens/{id}/visual` shows
    the outline and a form for the selected node, generated from the model's descriptors
    (`FormSchema`); saving checks the whole screen and stores the same draft as the JSON editor.
    Every component of `examples/demo` round-trips through its form unchanged (test); pages looked
    at with headless Chrome screenshots.
71. **T-029 C3 — palette (T-029 done)**: add (after / inside / to a list), move up/down, into the
    container above, out, wrap, duplicate, delete — `Palette` on JSON paths, each change checked
    and saved as the draft. Starters per component type (test); a repeat takes the screen's data
    source; renaming its alias renames the uses. Acceptance: the weather app's `main` and every
    demo screen are rebuilt from empty over HTTP with only editor operations, byte-identical.
72. **T-031 W1 — API probe + heuristics** (owner: T-031 before T-030): `ApiProbe` (public hosts
    only, each redirect hop checked, 2 MB like the screens), `ApiShape` (lists of objects, field kinds, role
    guesses) tested on TVMaze, Rick and Morty and JSONPlaceholder; new filter `plain` (API HTML →
    text).
73. **T-031 W2 — the wizard page**: `/admin/wizard` probes an API, offers its lists and fields with
    the guesses pre-filled, and creates a list screen (cards, max 20) and a detail screen (own
    source `…/{{params.id}}` or fields passed from the list) as drafts; raw keys are refused. Real
    TVMaze on the emulator: list with posters → tap → detail. Found on the way: `GET
    /screens/{id}?id=…` treated the query `id` as the screen id (Ktor `parameters` merges path and
    query) — every screen with a param named `id` was broken; now path parameters only. The probe
    limit is the screens' 2 MB (TVMaze `/shows` is 373 KB).
74. **T-031 W3 — field picker + data source form (T-031 done)**: data sources are tree nodes with a
    generated form (add/delete), the field picker probes the screen's sources and lists every
    `{{binding}}` with its value (inside a repeat: the item's fields) — a chip inserts it at the
    cursor (inline JS, ~15 lines). Found by the tests: saving the screen form would have dropped
    the data sources once `data` left the form. Editor docs moved to `docs/admin-editor.md`.
75. **Live dashboards concept + PoC** (owner, 2026-11-24): the owner wants beautiful live
    dashboards on RC and live edit preview, with an always-open connection instead of a refresh
    button, while static screens stay as they are. PoC (thrown away): Robolectric + emulator,
    Ktor WebSocket pushing RC **data-update documents** (`DOC_DATA_UPDATE`) — 10 updates/s, ≈ 4 KB,
    ≈ 4 ms apply, gauge animates between values. Found: named variables/arrays need `Global { }`,
    `anim()` on array elements freezes, updated texts are not re-measured
    (`docs/remote-compose.md` behaviors 18–20, "Live updates"). → [ADR 0029](decisions/0029-live-screens-websocket-data-updates.md),
    T-047 (live screens + dashboard components), T-032 moved onto the same channel, roadmap step G.
    Owner then put live first: T-047 `ready`, T-032 next, T-030 templates after them (templates
    build on live screens and dashboard components).
76. **T-047 step 1 — dashboard components**: `gauge`, `sparkline`, `kpi` (model, JSON, validation,
    DSL, `render/Dashboard.kt`, admin palette group), demo `dashboard` screen, goldens at phone and
    tablet width, checked on the emulator. Values are strings so `{{bindings}}` work unchanged
    (`NumberList`). Found: equal texts share one RC id (remote-compose.md behavior 21).
77. **T-047 step 2 — live screens on the server**: `live` on screens (JSON, DSL, admin form),
    `X-Composecast-Live`, WebSocket `/screens/{id}/live` sending the full document first and then
    RC data-update documents only when something changed (structure fingerprint decides full vs
    update), demo `live` screen with simulated metrics. Found: an update document is as large as
    the full one (state/animation kept, bytes not saved).
78. **T-047 step 3 — live screens in the app (T-047 done)**: `ComposeCastClient.liveScreen`
    (OkHttp WebSocket, backoff), `ComposeCastScreen(live = …)` applies data updates in place while
    the app is started, shell wiring, Maestro `live.yaml`. On the emulator the demo moved once a
    second for a minute; Home/Back closed the socket, returning and a server restart reconnected.
    Two bugs only the device showed (rule 5): a double connection from reading Compose state in an
    effect, and a refused connection for the previous screen after Back. Next: T-032 live preview.
79. **T-032 — live draft preview**: one preview id per admin user and screen, updated in place by
    every saved draft and served as a live screen (500 ms), so the phone follows the panel without
    a new QR code ([ADR 0030](decisions/0030-live-draft-previews.md)); a new registry is always a
    full frame; logout revokes. Preview app: "Preview ·" title, no refresh button on live screens.
    Emulator: edit → phone in 1.2 s; `scripts/verify-live-preview.sh` makes it repeatable.
80. **T-030 — app templates**: new module `app-templates` with the bundle format
    ([ADR 0031](decisions/0031-app-bundle-format.md)) and News, Shop, Events, Weather (live, with
    the T-047 dashboard components) and Blank; admin "Templates" page applies a template as drafts
    (prefix on id clashes, optional colors) and "Publish all"; an empty app opens on it. Checked on
    the emulator from an empty database with the real APIs; the device showed a too-wide key figure
    (now ellipsized) and uneven columns, both fixed. DummyJSON rejected: WebP images.
81. **T-048 — phone preview in the panel** ([ADR 0032](decisions/0032-phone-preview-rendered-by-robolectric.md),
    amends 0013): new module `preview-renderer`, an optional HTTP service that plays RC documents
    with `sdk-android`'s player under Robolectric native graphics (a never-ending test started by
    `JUnitCore`; `installRenderer` copies the unit-test classpath, AGP's test config and android-all
    for offline use). The visual editor shows the saved draft in a phone frame when
    `COMPOSECAST_PREVIEW_RENDERER_URL` is set. Measured: 56–71 ms per render on macOS, 90–120 ms in
    Docker amd64 emulated on Apple silicon (PNG byte-identical), edit → new image 0.14 s. Limits:
    linux/amd64 only (no arm64 native runtime), static first viewport. Rule R12, CI job
    `preview-renderer`, compose profile `preview`.
82. **On-device screen values & `slider` → `gauge` / `text` interaction**: screen-level `values`
    (`ScreenValue`: `default`, `min`, `max`; `default` may bind to server data) and `Component.Slider`
    (`controls`, optional `step` notches with haptics) in `protocol`, `sdk-server` and `server-admin`
    (`Palette` + generated forms). `ScreenValues.kt` reserves a float id ahead of time
    (`reserveFloatVariable()`) so a `Gauge` or `Text` (`createTextFromFloat` + `textMerge`) rendered
    *above or below* the slider reads the exact same `RcFloat` written by the slider's `TouchExpression`.
    Verified on Robolectric (`InteractiveSliderTest`: drag updates gauge above, leaves second slider
    untouched, survives `DOC_DATA_UPDATE`) and on the Android emulator (zero server requests during
    drag; 1:1 finger tracking inside `verticalScroll`). Demo screen `interactive` + golden.
83. **Spike: custom components as raw RC JSON** (2026-11-26, branch `spike/rc-json-fragment`, not
    merged): owner's idea — components written (also by an LLM) as `RemoteComposeJsonParser` JSON,
    stored by name, used in our screen JSON and rendered into the same RC document. A fragment
    parsed into our `RemoteComposeWriter` mid-`Column` renders and routes `hostAction` (variant b);
    a whole-document RC JSON path (variant a) lacks `image` and closes extension points, so b wins.
    `definePattern` macros work when parsed before `root {}`. Facts:
    [remote-compose.md → RC JSON](remote-compose.md#rc-json-remotecomposejsonparser--spike-for-custom-components-verified-alpha23-2026-11-26).
    Then [ADR 0033](decisions/0033-custom-components-raw-rc-json.md) (raw RC JSON only in component
    bodies, screens stay semantic, versioned by RC release) and task T-049 (emulator check in K2).
84. **T-049 — custom components in raw RC JSON** ([ADR 0033](decisions/0033-custom-components-raw-rc-json.md),
    owner 2026-11-26: before T-010): `{"type": "custom", "component": id, "args": {…}}` on screens;
    definitions (`components/<id>.json` or the admin's **Components** page) with typed params and a
    raw `RemoteComposeJsonParser` body, whitelisted and trial-parsed, spliced into the screen's own
    writer through `RcJsonBridge` (the parser's package). Versioning by `rcVersion`: a definition from
    an older RC release that fails is `broken` and skipped, not fatal. Demo `custom` (four tiles with
    SVG-path icons, like a parcel app's home) checked on the emulator; new RC facts 9–13 (canvas units
    are pixels, path commands, Robolectric taps need a drawn frame).
85. **T-049 follow-up — argument form from params** (owner 2026-11-26): a `custom` use in the visual
    editor gets one input per param of its component (description, type hint, default, required
    mark) and a choice of live components, instead of a raw JSON `args` field; empty optional args
    are left out, switching components starts from the new one's required samples.
86. **T-050 — close CI gaps & `sdk-android` unit tests** (2026-11-26): added `:app-templates:build`
    and `:sdk-android:testDebugUnitTest` to `scripts/verify.sh`; added `ComposeCastClientTest` on
    `ktor-client-mock` covering 200/304 ETag cache, LRU eviction, 426 Upgrade Required, HTTP errors,
    `listScreens`, and `getBrand`.
87. **T-051 — server security hardening** (2026-11-26): `HttpDataLoader` now blocks private/loopback/
    link-local hosts and checks every redirect hop (closing the SSRF gap deferred from T-026);
    added per-IP `LoginRateLimiter` + `Dispatchers.Default` for BCrypt on `POST /admin/login`;
    sanitized HTTP 500 error responses in `server-app`; added `Content-Security-Policy` to admin
    pages.
88. **T-052 — Android client cleanup** (2026-11-26): unified `ComposeCastClient` onto a single
    Ktor `OkHttp` engine (removed `ktor-client-android`), added configurable `HttpTimeout`
    defaults (with infinite timeout on WebSocket sessions), and restricted `app-shell` HTTP logging
    to debuggable builds.
89. **T-053 — SQLite migrations, foreign keys & session cleanup** (2026-11-26): enabled
    `PRAGMA foreign_keys = ON` and `PRAGMA user_version` schema versioning in `StoreDatabase`, added
    `ping()` and `StoreDatabaseTest`, and wired startup + hourly `deleteExpiredSessions()` in admin
    mode.
90. **T-054 — server I/O offloading, `/health` DB readiness & shutdown** (2026-11-26): offloaded
    blocking HTTP calls in `PhonePreview`, `WizardPages`, and `VisualPages` to `Dispatchers.IO`;
    `/health` pings SQLite in admin mode (503 on failure); `DataDirReloader.stop()` wired to
    `ApplicationStopping`.
91. **T-057 — component designer** (2026-11-26, [ADR 0034](decisions/0034-component-designer.md)):
    owner: "I cannot create any meaningful component" (raw RC JSON only). `design` on component
    definitions, compiled to the RC JSON body (`ComponentDesign.toBody`); demo `promo-card`
    (golden, tap test); admin designer (`designer.js`: SVG artboard, tools, layers, properties,
    params, undo, SVG import, auto-save). Found: RC `offset` moves drawing but not touch, and a
    click covers padding (remote-compose.md → RC JSON 14–15).
92. **Screens list thumbnails** (2026-11-26, owner): each row of the admin's Screens list shows the
    screen as the phone draws it (`/admin/screens/{id}/thumb.png`: the T-048 preview PNG scaled to
    180 px by the server, lazy-loaded); without a preview renderer the list is unchanged.
93. **Admin side menu, component images, designer Code panel** (2026-11-26, owner): the top
    navigation became a side menu with icons and labels (like Canva); the Components list shows
    each component cut from its phone preview; the designer shows the component JSON (kept in sync
    both ways) and the compiled Remote Compose JSON under the artboard; new components always start
    as a drawing (the "Start with" choice was removed).
94. **Designer: Bézier pen and point editing** (2026-11-26, owner, T-057): the pen draws curves
    like Figma (click = corner, drag = smooth point); existing paths (drawn or imported SVG icons)
    can have their points and handles edited, points added on a segment, toggled corner/smooth and
    removed.
95. **Screens as a card grid, readable dates** (2026-11-26, owner): the Screens list became a grid of
    rectangular cards (thumbnail, title, id, status, "Published 2 hours ago by …"); every publish
    time in the panel is relative ("yesterday at 21:15", "2 Nov") with the exact UTC time as a
    tooltip (`Dates.kt`).
96. **Three-tier Android architecture & public SDK plan** (2026-11-27, owner,
    [ADR 0035](decisions/0035-android-sdk-public-api.md)): keep `app-preview` and zero-code
    `app-template`, and make `io.composecast:sdk-android` a first-class Material 3-free SDK
    dogfooded by `app-shell` and usable directly by external Android apps (Reposilite publishing
    kept per ADR 0019). Added Roadmap H and tasks T-058…T-061.
97. **Static analysis and explicit API** (2026-11-28, T-055): `detekt` 1.23.8 on every Kotlin
    module (root `build.gradle.kts`, rules in `config/detekt/detekt.yml` on top of the defaults,
    a `verify.sh` step, also in `--quick`); `explicitApi()` in `protocol`, `sdk-server` and
    `sdk-android` with the existing visibility kept (no API removed). Detekt findings fixed (long
    lines, unused catch variables, an unused `visibilityIds` parameter in validation); the
    largest files are excluded from `LongMethod`/`CyclomaticComplexMethod` until T-056 splits them.
98. **Android SDK core hardening** (2026-11-28, T-058, [ADR 0035](decisions/0035-android-sdk-public-api.md)):
    `ComposeCastConfig.headers` (suspend provider, REST + WebSocket, protocol headers win) and
    `cacheSize`; `ComposeCastClient` is `Closeable`, `rememberComposeCastClient`;
    `ComposeCastError` + `toComposeCastError()`; `listScreens`/`getBrand` throw
    `ComposeCastHttpException` instead of Ktor types; `consumer-rules.pro` in the AAR, checked with a
    minified `app-template` on the emulator (RC needs no rules); visibility audit (4 `protocol`
    helpers now `internal`), KDoc on the whole SDK.
99. **Android SDK high-level composables** (2026-11-28, T-059, [ADR 0035](decisions/0035-android-sdk-public-api.md)):
    `ComposeCastView` + `ComposeCastUiState`, `ComposeCastNavigator` (back stack of `Action.Navigate`,
    saved as `ActionCodec` strings), `ComposeCastFlow` (Back, default Navigate/Reload/OpenUrl, `onAction`
    interception), `ComposeCastDefaults` slots without Material (new rule R13). `ComposeCastFlowTest`
    drives them against a real server under Robolectric; golden `sdk-error-slot.png`.
100. **`app-shell` dogfoods the SDK** (2026-11-28, T-060, [ADR 0035](decisions/0035-android-sdk-public-api.md)):
    `ComposeCastApp` is a Material 3 frame around `ComposeCastFlow` + `rememberComposeCastNavigator`;
    its private back stack saver, fetch state machine, live wiring and player call are gone. No SDK
    change was needed. Verified on the emulator: `smoke`, `live`, `layouts`, Preview `connect`, plus
    rotation, error + Retry (server stopped and restarted) and Refresh hidden on a live screen.
101. **Admin login limiter hardening** (2026-12-01): `X-Forwarded-For` is now used only behind
    explicitly trusted proxy CIDRs; the limiter bounds tracked addresses and prunes expired entries.
102. **AI chat empty state** (2026-12-01): removed the instructional sentence from the message display;
    the separate prompt field remains the place to enter messages.
103. **AI component suggestions auto-apply** (2026-12-01): valid generated JSON now updates the active
    editor immediately; only the latest chat message can undo its applied change.
104. **AI chat composer polish** (2026-12-01): the transcript uses a borderless card surface, and
     Enter sends while Shift+Enter adds a line break.
105. **AI-generated screen layouts** (2026-12-01, T-062, [ADR 0036](decisions/0036-ai-screen-authoring.md)):
     the visual editor reuses the configured AI client to generate a title and component tree,
     validates and saves the draft, and preserves data-source configuration without sending its
     URLs or headers to the provider. The latest AI change can be undone while the draft is unchanged.
106. **Fix: AI screen assistant on the screen's main page** (2026-12-01, T-062): `/admin/screens/{id}`
     renders the visual editor through `ScreenPages.editor`, which did not pass `hasAi`, so the card
     said "AI is not configured" there even with AI set up; only `/visual` worked. Covered in `ScreenAiTest`.
107. **Collapsible component tree** (2026-12-03, T-029): the visual editor's tree gets file-explorer
     style ▾/▸ toggles per level (Alt+click = whole subtree) plus Collapse all / Expand all; state is
     per screen in `localStorage`, the selected node's ancestors stay expanded. Playwright-covered.
108. **Selection frame on the phone preview** (2026-12-03, T-029): `phone.png?node=` frames the selected
     component (border + inset padding in the preview JSON only; `PreviewHighlight`). The first version
     (border only) was invisible on images: RC paints decorators under the content
     ([remote-compose.md](remote-compose.md) fact 17). Checked with the real renderer on the demo
     screens (text, image, button in dark mode, nested column).
109. **JSON code editor** (2026-12-03, [ADR 0037](decisions/0037-json-code-editor-codemirror.md)): the
     JSON textareas (visual editor's Code card, screen, component, revision) become CodeMirror 5 with
     highlighting, bracket matching, folding (folded blocks show `{ row … }`), search, Format,
     Select/Copy block and a cursor path breadcrumb linked to the tree. Found on the way: the admin CSP
     blocked CDN stylesheets, and foldgutter set in the constructor draws no markers until a scroll.
110. **Fix: `spacing` made scrolling rows taller** (2026-12-03): reported on the owner's `allegro2`
     story row (spacing 12 → ≈70 dp of empty space below). RC measures a wrap-height row against its
     visible width and the spacer boxes used it up, so off-screen columns were measured too narrow
     ([remote-compose.md](remote-compose.md) behavior 21). Plain rows/columns without weights now use
     RC `spacedBy`; checked with the real renderer (spacing 0/12/32 → same height), goldens unchanged.
111. **Remote Compose alpha23 → alpha25** (2026-12-03, owner asked): the procedural DSL changed
     (typed enums/shapes, `global`, top-level math, several functions made `internal`); 49 call sites
     migrated in `sdk-server/render`, two internals reached by name (`RcInternals.kt`). Behavior kept:
     all screenshot goldens identical, preview renderer and emulator (Maestro smoke/layouts/live) OK,
     known facts re-checked ([remote-compose.md](remote-compose.md) → alpha23 → alpha25).
112. **Screen AI prompt: fewer rejected screens** (2026-12-03, owner: generated screens usually failed
     validation): the prompt now lists every modifier field with its type (`scroll` was described
     without values, the model sent `true`), says `custom` accepts a modifier, and that `{{…}}` is a
     validated binding (the model wrote placeholders like `{{user.name}}`). It had also wrongly
     offered `{{brand.field}}` for screen colors (only hex is valid there). A test pins the claims.
113. **Code card collapsible, no jump to the code** (2026-12-03, owner): the visual editor's Code card
     is collapsed by default (state remembered), and selecting a tree node no longer scrolls the page
     to the JSON (CodeMirror's `scrollIntoView` scrolled the window; a Playwright check saw 795 px).
114. **Fix: images invisible after some custom components** (2026-12-03, owner's `inpost` screen): RC
     draws an alpha-1 image with the paint left by an earlier canvas; an `action-tile` with a
     transparent badge left alpha 0 ([remote-compose.md](remote-compose.md) behavior 22). Found by
     rendering variants with the real player (other image, sizes, sections removed). Images and icons
     are now written with alpha 0.999; both players draw the screen correctly, goldens unchanged.
115. **Screen padding is a screen field, default 0** (2026-12-03, owner: no margin around the
     document in the Preview app): the renderer used to wrap every screen in a fixed 16 dp
     (`SCREEN_PADDING`); now `ScreenDefinition.padding` (Screen form in the visual editor, absent = 0).
     Bundled demo screens, templates and the panel's component preview set 16 dp, so all goldens are
     unchanged; the binder now carries the field over (it rebuilt bound screens without it).
116. **Screens list order by drag and drop** (2026-12-03, owner): editors drag the screen cards on
     `/admin/screens` (only the cards, not the action cards); the order is saved on drop
     (`POST /admin/screen-order`, setting `screen_order`) and affects only the admin list. New screens
     go last. Playwright drags a card and checks the order after a reload.
117. **Custom component name + link in the visual editor** (2026-12-05, owner): a selected `custom`
     node reads `custom (story-bubble)` in the tree and the panel heading, and the panel gets an
     "Edit component" link to its designer (`/admin/components/<id>/design`) or, for a raw RC JSON
     component, its JSON editor (`Editing.componentLink`, only for live components).
118. **Designer params name + usage** (2026-12-05, owner): each param in the component designer shows
     `Name: <name>` and a **Usage** snippet `{{params.<name>}}` with a Copy button (selects the snippet
     where the clipboard is unavailable, e.g. plain HTTP), then Type, Default, Description — so it is
     obvious params are referenced by name. Playwright adds a param and copies its usage.
119. **Designer tabs Design / Params** (2026-12-05, owner): the Component panel moved from the left
     column to the middle, behind tabs above the artboard. **Design**: size presets with the exact
     size fields (Height, Corners, Artboard width, Width on screen), tools, artboard, AI assistant.
     **Params**: Title, Description, params. Layers, Properties, the phone, Publish, Code and History
     stay in both. `#params` keeps the tab on reload. Next (backlog): a selected layer highlights the
     params it uses.
120. **Fix: designer Size reference ID** (2026-12-05, owner): in debug mode the `admin:designer.size`
     ID button showed as an empty square (the designer's `.tools button` padding/border squashed its
     icon); `.tools button` rules now skip `.ui-id-btn`. Playwright checks its size and icon.
121. **Canvas size first** (2026-12-05, owner): the New component form asks "How much space does it
     need?" (Full, Tall, Half, Square, Vertical, or Custom width/height/width on screen) and the
     designer opens on that canvas; presets live in one list (`SIZE_PRESETS`) for the form and the
     designer's Size buttons. The designer's size row is the canvas: Canvas width, Canvas height
     (also the height on the phone), Width on screen. The component-wide **Corners** field is gone:
     rounded corners belong to a rect's radius; new components and the AI examples no longer set
     `cornerRadius` (still supported, so existing components keep their rounded clip, editable in
     Code).
122. **No size in the New component form** (2026-12-05, owner): picking the size while typing the
     id made no sense; the form asks only the id again, a new component starts on the default
     canvas (Full, 360×120 dp) and the size is changed in the designer's size row (presets from
     `SIZE_PRESETS`). Reverts the form part of entry 121.
123. **Canvas = checkerboard** (2026-12-05, owner): the designer's white sheet (a preview of the screen
     background, not part of the component) is gone; the canvas itself is the checkerboard of
     width × height (transparent, as on the phone), outside it the stage is plain. The page explains
     the canvas: the space the component takes on the screen. The designer no longer writes
     `"cornerRadius": 0` into the JSON.
124. **No "Width on screen" in the designer** (2026-12-05, owner): the component fills the place the
     screen gives it (screen width, grid cell, row weight), so a component-level 50% only shrank it
     inside its cell. The field is gone and the Size presets set only the canvas (Half/Square/Vertical
     = 172 dp tiles for a grid of 2); the AI prompt says not to set `fillWidth`. An old `fillWidth`
     < 1 still works (one component on the owner's server) and the size readout names it.
125. **Design width + Fill / Wrap** (2026-12-05, owner): `ComponentDesign.widthMode` — `fill`
     (default, `fillMaxWidth`; the width is only the design width, elements follow anchors) or
     `wrap` (RC JSON `width` = the design width; verified in alpha25 sources, compat
     `DesignWidthModeTest` and on the emulator). The designer's size row: Design width, Canvas
     height, Width Fill / Wrap with a hint; Wrap disables anchors. The AI schema knows `widthMode`.
     Next (backlog): height that keeps proportions / fills the parent, after RC research.
126. **RC research from a local androidx clone** (2026-12-05, owner): `docs/remote-compose.md` (How
     to research the API) explains reading `compose/remote` from `~/androidx` at the release commit
     (`git log -S` on `libraryversions.toml`; alpha25 = `4b0d353e601^`, identical to the published
     sources jar), what it adds over the jars (tests, Documentation, history) and the next alpha's diff;
     agents may `git pull --ff-only` it.
127. **"Height", not "Canvas height"** (2026-12-05, owner): the size row reads Design width, Height,
     Width. "Design" stays only on the width (under Fill the phone's width differs); the height is
     always the height on the phone.
128. **Repeat Items typed in the form, editor columns, refused-save message** (2026-12-05, owner):
     a JSON-value field read a bare word (`products.items`) through `Json.parseToJsonElement`,
     which keeps it as an unquoted literal, so a repeat's Items could never be changed in the form
     ("Invalid value"); bare words are now text (`FormSchema`). The autosave shows the server's
     problems instead of only "Invalid value". A long data source address widened the middle
     column over the tree (`2fr` = `minmax(auto, 2fr)`): the columns are `minmax(0, 2fr)` now.
129. **A selected repeat is framed on the phone** (2026-12-06, owner): selecting a `repeat` showed
     "Cannot build this screen" (the frame is a modifier, a repeat has none). `PreviewHighlight`
     wraps the repeat's items in a container like its parent and frames that; checked with the
     real preview renderer on the owner's screen.
130. **Repeat Items is picked from the data's lists** (2026-12-06, owner: "why not a dropdown?"):
     the Items field suggests every list the screen's sources hold (`products.items`), loaded after
     the form; a list chip sets the path without braces. Typing a path or a zip object still works.
131. **Designer: Show params** (2026-12-06, owner): a header checkbox shows the `{{params.x}}`
     texts use instead of their defaults, as chips on one line (a name is longer than its value).
132. **Designer: the selected layer's params are framed on the Params tab** (2026-12-06, owner).
133. **Designer color picker offers the color params** (2026-12-06, owner): a *Params* section in
     the shared picker (`opts.tokens`) sets `{{params.x}}`; text params are not listed.
134. **Designer: `{ }` params button next to Text and On tap** (2026-12-06, owner): lists the
     component's params of the field's type, greyed out while there is none.
135. **Show params reworked** (2026-12-06, owner): the checkbox sits next to *Layers*; layers list the
     params they use, the canvas frames those elements in blue and keeps the default texts.
136. **Designer Params list readable** (2026-12-06, owner): no per-param *Usage* field (the `{ }` picker
     inserts params); the *Params* heading shows `{{params.name}}` once and has the `admin:designer.params`
     debug ID; each param is a tinted card with a header bar (name chip), Type + Default side by side.
137. **Designer tabs look like tabs** (2026-12-06, owner): *Design | Params* are an underlined tab bar
     (`button.tab`, the active one in accent with a 3 px underline on the bar's line) instead of chips.
138. **Components list: used / not used** (2026-12-06, owner): `/admin/components` splits into *Used on
     screens* (with links to the screens, from their draft or live JSON) and *Not used*.
139. **Visual editor: custom components + error list card** (2026-12-06, owner): under the tree a card
     lists the custom components the screen uses (count, select, edit) and the *On error* list, which
     left the tree card.
140. **Admin logo and brand icons** (2026-12-06, owner): the header shows the compose-cast logo (the app's
     ripple-medallion launcher icon on the Preview app's slate frame, also the favicon); *Start from a
     template* and *Create custom components* use icons in the same style (`brandIcon`) instead of emoji.
141. **Designer color picker offers brand colors** (2026-12-06, owner): a *Brand* section under *Params*
     lists Primary … Outline as `{{brand.x}}` (shared picker: `tokenGroups`).
142. **Admin accent = the logo's teal** (2026-12-06, owner): `--accent` `#127a76` (light, white text
     5.2:1) / `#45c4bc` (dark, with `--on-accent` `#0b1f24`, 8:1) instead of indigo; links, buttons,
     chips, the JSON editor's selection and the designer's selection frames and handles follow it.
143. **New screen / New component forms on top; designer Code card like the screen editor's**
     (2026-12-06, owner): the create forms sit above the lists; the designer's Code is a collapsed
     `details` card (remembered) with the shared CodeMirror JSON editor, so it never takes focus.
144. **Weather app is no longer a milestone** (2026-12-06, owner,
     [ADR 0038](decisions/0038-weather-app-not-a-milestone.md)): README "Example app" section and its
     screenshots removed, T-025 `dropped`, roadmap step 0 removed (VPS/HTTPS check → B3), feature
     checklist Etap 6 renamed; the Weather template and the demo `data` screen stay.
145. **`server-scripting` removed** (2026-12-06, owner, [ADR 0039](decisions/0039-no-screen-kts-scripting.md)):
     the empty `.screen.kts` placeholder module, its Dockerfile `COPY`, `verify.sh` step and
     architecture rule R8 are gone; JSON reload and the admin panel cover the use case.
146. **Tech-debt review → two tasks** (2026-12-06, owner): T-063 (admin assets out of templates,
     vendored HTMX/CodeMirror, CSP without `unsafe-inline` scripts) and T-064 (Gradle 10 readiness:
     detekt 2.x, `preview-renderer` delegate syntax).
147. **README badges** (2026-12-06, owner, like Picfort): latest release, downloads, lines of code
     (`.github/workflows/badges.yml` → shields endpoint JSON on the `badges` branch), Remote Compose
     version (checked against `libs.versions.toml` by `check-docs.sh`), platform, license.
148. **Developers first + Remote Compose showcase** (2026-12-06, owner,
     [ADR 0040](decisions/0040-developers-first-and-remote-compose-showcase.md)): mission rewritten
     (primary audience Android developers, admin panel = their team's CMS, new success criteria: a real
     app uses it, first screen < 30 min, RC showcase); roadmap steps I (T-061, new T-065) and S (new T-066
     gallery + matrix, new T-067 community-players spike amending ADR 0022, then T-018/017/020/019/021/022);
     T-010/027/028/034 `later`, T-057 frozen, T-033/035/036/037/038/046 dropped, ADR 0025 deferred.
149. **README shows the admin panel; T-068 mixed apps** (2026-12-06, owner): four admin screenshots
     (visual editor, data binding, component designer, screen list) generated by
     `scripts/admin-screenshots.sh` (real server in admin mode with `examples/demo` + preview-renderer,
     Playwright `AdminReadmeScreenshots`); device screenshots cut to four. New T-068: native ↔ server
     screen bridge (host variables via RC `setUserLocal*`, app events with arguments, guide + sample),
     verified player API in alpha25 sources; host variables moved there from T-017.
150. **T-067 community RC players spike** (2026-12-06, [task](tasks/T-067-community-players-spike.md)):
     tested all 13 demo `.rc` documents (RC `1.0.0-alpha25`) across five community players.
     `yschimke/rc-players` (`v4.6.0`, `92a7cb8`, CMP — same code as its SwiftPM XCFramework and Wasm
     bundle) loads and renders **13/13 pixel-faithfully** (including images, icons, custom SVG/gradient
     components, dashboards, adaptive layouts, `StateLayout`, and sliders).
     `camaelon/remotecompose-experiments` C++/Skia (`84b4100`) parses 13/13 and renders 9/13 faithfully
     (4/13 miss only `LAYOUT_IMAGE` op 234 painting). `jamesgoodwin/remotecompose-ios` (`016a7d7`)
     parses 1/13 and renders 0/13; `deanalvero/remotecomposeplayer-cmp` (`da75737`) parses 0/13;
     `deanalvero/RemoteComposeUI` (`231fa0d`) is an early 20-opcode SwiftUI prototype. Compatibility
     table added to `docs/remote-compose.md`; recommendation: keep ADR 0022 while finishing Android
     integration (T-061/T-068/T-065), and when iOS (or Web) returns, build on `yschimke/rc-players`.
151. **Experimental iOS preview sample (`examples/ios-preview/`)** (2026-12-06, owner,
     [ADR 0041](decisions/0041-experimental-ios-preview-via-rc-players.md)): added a minimal SwiftUI
     iOS app (`project.yml` + `ComposeCastIosApp.swift`) powered by `yschimke/rc-players` (`4.6.0`
     SwiftPM XCFramework, verified on iPhone 17 Pro / iOS 26.5 Simulator against `server-app` on
     `main`, `dashboard`, `custom`, `interactive`). Android remains the primary, CI-tested target.
     Simulator builds exclude `x86_64` (the XCFramework's simulator slice is arm64-only); the README
     "On the device" table now shows Android goldens and iOS Simulator captures (`docs/images/ios/`)
     of `main`, `dashboard`, `collections`, `custom` side by side.
152. **T-069 Click-to-select on the phone preview** (2026-12-07,
     [task](tasks/T-069-phone-preview-click-to-select.md)): `sdk-android` exposes
     `ScreenDocument.layoutNodes()` (`LayoutNodeBounds` via `CoreDocument.rootLayoutComponent` +
     `Component.getBoundsInSemanticParent` + `CoreSemantics`), `preview-renderer` returns PNG +
     measured bounds via `POST /render?format=json`, `server-admin` tags preview-only JSON with
     `PreviewLayoutTags` and serves cached bounds at `GET /admin/screens/{id}/phone-layout.json`,
     and `visual.ftl` adds a hover highlight + tooltip + click-to-select overlay (clicking the same
     spot again cycles up to enclosing containers). Verified with Robolectric, Ktor, and Playwright
     Chromium E2E tests.
153. **T-070 Undo / Redo for visual edits & delete safety** (2026-12-07,
     [task](tasks/T-070-visual-editor-undo-redo.md)): added `DraftUndoHistory` (bounded per-screen
     20-snapshot undo/redo stack), `POST /admin/screens/{id}/visual/undo` and `/redo`, toolbar Undo/Redo
     buttons synced on autosave (`X-Composecast-Can-Undo`/`Redo`), `Ctrl+Z` / `Ctrl+Shift+Z` / `Ctrl+Y`
     shortcuts outside text inputs, and `data-confirm` confirmation on Delete actions in `visual.ftl`.
     Verified with unit tests and Playwright Chromium E2E tests.
154. **T-071 Brand color tokens in screen components & visual editor color picker** (2026-12-07,
     [task](tasks/T-071-brand-colors-in-screens.md)): screen component and modifier color fields now
     accept `{{brand.<field>}}` tokens (`primaryColor`, `secondaryColor`, `backgroundColor`,
     `surfaceColor`, `textColor`, `outlineColor`) in `:protocol`, resolve them to RC themed colors
     (automatic Light/Dark switching, lazy `brand.secondary` so existing screens stay byte-identical)
     in `:sdk-server`, and expose them in the **Brand** group of the visual editor's color picker.
155. **RC alpha24/alpha25 gap audit** (2026-12-07, owner request): diffed the published sources
     jars (alpha23 → 24 → 25) against our alpha23 catalog — 18 new opcodes, none emitted by
     compose-cast yet: native **text input** (`TextInputLayout`/`EditableText`, player auto-installs
     an `EditText` overlay — supersedes the "RC has no text input" note and the T-021 premise),
     **nested documents** (`LAYOUT_RC_DOC` + `player.setRcResolver` + inline `BinaryData`), property
     bundles, data maps with dynamic keys, `Modifier.onEvent`, clip-path, a software **3D** scene
     DSL (~25 primitives, lights, cameras), relative/conic/AVD paths, DEFLATE `compress()` header
     tag; `remote-creation-compose` now publishes **JVM variants** (KMP since alpha24). Recorded in
     [remote-compose.md](remote-compose.md) (gap audit + playbook correction: the bump-minus-one
     release commit is exact only for `remote-creation-core`, ~50 `remote-core` files differ).
     alpha26-dev switches the default measure engine to `COMPOSITIONAL_MEASURE` (Lean 4 spec) —
     upgrade watch added; T-021 task file noted.
156. **T-021/T-022 plans updated for the alpha24/25 gap audit** (2026-12-07, owner): T-021 rewritten
     — RC-native text input first (`TextInputLayout`/`EditableText`; the player auto-installs the
     `EditText` overlay), `CustomComponent` for map/video deferred until a use case. New
     **compatibility gate**: players throw on unknown opcodes and API-level negotiation cannot tell
     alpha23 from alpha25, so `X-Composecast-Player-Version` (today a placeholder `"1.0"`, ignored
     by the server) must become a real capability signal (amends ADR 0021), and the preview-renderer
     image must move to the alpha25 player before new ops ship. T-022 gains nested documents
     (`rcDoc`/`setRcResolver`/inline `BinaryData`), DEFLATE `compress()`, `onEvent`, vectorized
     particles, sound renames and 3D scenes; T-066's matrix must cover the audit groups; roadmap
     S7/S8, queue labels and feature-checklist wording updated.
157. **T-061 Android SDK consumer sample, CI verification & developer guide** (2026-12-07,
     [task](tasks/T-061-sdk-consumer-sample-and-docs.md)): `distribution/android-sdk-sample/` — a
     plain Android app (no plugin, no shell) on the published `io.composecast:sdk-android`, two
     tabs (`ComposeCastFlow` with a native overlay pushed from `Action.Custom`, `ComposeCastView`
     with query params + reload); `scripts/verify-sdk-consumer.sh` builds it debug + **release with
     R8** from the Maven dry run (part of `verify.sh`, `--install` for the emulator);
     `docs/guides/android-sdk.md` (3 levels, headers/auth, live, dark mode, errors, R8,
     negotiation), README's three integration paths. Verified on the emulator with Maestro
     (back stack, interception, params; server log shows 304 ETag revalidation). Dogfooding find:
     a native screen must **overlay** the flow, not replace it (composition loss resets the back
     stack) — fixed in sample + guide.
158. **T-072 Player version header carries the built-with RC version** (2026-12-07,
     [task](tasks/T-072-player-version-header.md)): `ComposeCastConfig.playerVersion` defaults to
     `BuildConfig.RC_VERSION` (generated from the version catalog, internal `RcPlayerVersion`
     alias) instead of the placeholder `"1.0"`; sent as `X-Composecast-Player-Version` on REST and
     WebSocket requests. Behavior-neutral — the server still negotiates on the RC API level; the
     per-version gate for post-alpha23 operations stays in T-021's ADR amending 0021. Guide,
     `protocol` KDoc and `sdk-android/AGENTS.md` updated; unit test asserts the default header.
159. **T-073 Unified pointer input PoC — global flag reverted** (2026-12-07,
     [task](tasks/T-073-unified-pointer-input.md)): per the owner's decision ("flaga globalnie,
     najwyżej wycofamy") enabled `FEATURE_UNIFIED_POINTER_INPUT` in the renderer and PoC'd it:
     static goldens unchanged, but alpha25's v2 pointer path repaints touch-bound merged text late
     (gauge label `100` instead of `100%` after a drag; legacy immediate — pixel-dump proof) and
     horizontal scroll did not engage under a Robolectric swipe at all. Flag reverted (one line);
     findings recorded in behavior 23 (upstream Pointer Input Refactor bug 567170463, the opt-in
     mechanism, PoC outcome). `allegro2` cross-scroll stays a documented RC limitation; retry the
     flag on alpha26+ or upstream maturity. Emulator PoC skipped: the AVD crashed and never
     reached adb; Robolectric evidence used instead.
160. **T-068 Mixed apps: host variables & typed app events** (2026-12-07,
     [task](tasks/T-068-mixed-apps-native-bridge.md), [ADR 0042](decisions/0042-mixed-apps-host-variables-and-events.md)):
     two-way native ↔ server-driven screen bridge without refetching. `protocol` adds `ScreenDefinition.host`
     (`HostVariable`, `HostType.Float`/`Text`), `{{host.*}}` binding + validation, and `Action.Event(name, args, value)`
     (wire `event:<name>?args`, backward-compatible); `sdk-server` allocates named `USER:` variables in `global { }`
     (`HostStates`), preserves `{{host.*}}` and `host` through `Binder`, and emits `hostAction(name, value)`;
     `sdk-android` adds `ComposeCastHostState` + `rememberComposeCastHostState()` (with `Saver` for rotation) and
     additive `hostState`/`onActionValue` on `ComposeCastScreen`/`View`/`Flow` (hiding alpha25 traps: `USER:` prefix
     asymmetry, `setLocal*` missing `View.invalidate()`, and float-map vs int-map — behavior 26). Added demo `host`
     screen (DSL + JSON byte-identical, golden `host.png`), `HostBridgeTest`, `ComposeCastHostStateTest`, the
     "Mixed apps" chapter in `docs/guides/android-sdk.md`, `docs/screen-json-format.md`, and the Mixed tab in
     `distribution/android-sdk-sample/`.
160. **T-066 Remote Compose showcase: gallery + capability matrix** (2026-12-07,
     [task](tasks/T-066-remote-compose-showcase.md)): the Procedural catalog in
     [remote-compose.md](remote-compose.md) gains a **Demonstrated** column (demo screen + golden,
     task, or reason; includes the alpha24/25 gap-audit groups), enforced by `check-docs.sh`;
     README coverage table; every demo screen starts with a one-sentence caption of the RC
     primitives it demonstrates and `main` links one screen per capability group ("Remote Compose
     showcase"); `parcel-tile`/`promo-card` carry semantics descriptions so
     `CustomComponentTapTest`/`HostBridgeTest` locate tap targets via `ScreenDocument.layoutNodes()`
     instead of fixed coordinates; goldens re-recorded and looked at; new
     `app-template/maestro/showcase.yaml` verified on the emulator (all 8 showcase screens, captions,
     back navigation).
161. **T-074 Admin visual language „granat + piasek", phase 2a** (2026-12-08,
     [ADR 0043](decisions/0043-admin-granat-visual-language.md), owner request): `/admin` restyled to
     the shared ink-&-signal language (warm sand / night navy, granat accent superseding the
     teal-accent note, hairline + radii ≤ 6 px, mono for data/headings/badges/labels, semantic
     status colours, inline-SVG theme toggle); `screens.ftl` auto-refresh badge shows its interval
     and draft meta reads „Draft pending · live published …". IA / class names / `admin:…` IDs /
     HTMX unchanged. Blind-reviewed mockup (Claude Code + Antigravity) before implementing; their
     craft findings fixed. `:server-admin:test` + `playwrightTest` green; `screens.png` +
     `visual-editor.png` re-recorded and looked at. `data-binding.png` / `component-designer.png`
     pending: the emulated preview-renderer hangs on the `data` screen's `phone.png` (external
     fetch under amd64 emulation) — retry in phase 2b.
162. **T-074 phase 2b sweep** (2026-12-08): the remaining old-chrome rules in `_layout.ftl` aligned
     to the granat tokens (26 rules: menu/cc-picker popovers lose soft shadows + large radii,
     textarea/select/group/tree/ai-* radii, thumb radii, `item-badge` rectangular mono, `--ok`/
     `--warn` for `.ok`/`.warning`, mono brand/`th`/`.fields-title`). `:server-admin:test` +
     `playwrightTest` green; `screens.png` re-recorded post-sweep. `visual-editor`/`data-binding`/
     `component-designer` re-record still blocked by the flaky emulated amd64 preview-renderer
     (egress verified OK) — tracked in T-074; proper fix = native arm64 renderer image.
163. **T-074 compact create bar + README refresh** (2026-12-08,
     [ADR 0044](decisions/0044-admin-compact-create-bar.md), owner approval): the two Screens
     action-cards replaced by a slim `.create-bar` of `.bar-link` links (same hrefs/gating,
     descriptions → `title`); dead `.action-*` CSS removed; Playwright assertion updated; screenshot
     helper captures static documents before the `data` screen. README admin section describes the
     granat language + create bar; `screens.png`, `visual-editor.png`, `component-designer.png`
     re-recorded and looked at. `data-binding.png` still blocked by the emulated renderer's external
     fetch (T-074).
164. **Admin: tree column + cached previews** (2026-12-08, owner): the visual editor's tree column
     starts at 340 px so its Screen link and Collapse/Expand all never cut to "Scr…" (Playwright
     check at 1000/1280/1440 px with the phone column). Screens/Components/Templates thumbnails:
     the global `no-store` made the browser fetch every thumbnail on every visit, and the `src` →
     `?theme=` swap fetched each one twice. Now one request per thumbnail, `ETag` +
     `private, no-cache`, and an unchanged screen answers 304 without calling the renderer.
165. **T-056 step 1: live screen fan-out** (2026-12-08): `LiveScreenHub` shares one render loop per
     `(screen, params, client RC version)` between all WebSocket viewers (N viewers = 1 upstream fetch
     + 1 render per tick, was N); late viewers start from the latest full document
     (`LiveFrames.document`). Route test: 2 sockets × 5 frames = ≤ 8 fetches (10 before).
166. **T-056 done: largest files split + shell logic tested** (2026-12-08): `server-admin` — every main
     file ≤ 350 lines (`VisualPages` → + `VisualModel`, `Editing`; `ComponentPages` → + design/preview
     routes, definitions; `PhonePreview` → + `PhoneRenderer`, `PhoneImages`; `ScreenAiPages` →
     + `ScreenAiProposals`; `ScreenModel`, `FormHelp`; one shared `urlEncoded`). `app-shell` —
     `ShellState.kt` (launch/links, reload-at-home, title, error text) + `ShellStateTest`, composables in
     `ComposeCastApp.kt`. Emulator (Maestro `smoke`, `live` through the new hub) green. Next: T-064.
167. **Ripple on touch down** (2026-12-10, owner's `inpost` screen on the phone): no press feedback
     on tiles that navigate — RC's click ripple starts only after the click (on up), and the screen
     is replaced first. Every click now gets `Modifier.ripple()` first (`applyAction`, expandable,
     designer tap areas as RC JSON `{"ripple": true}`), which starts on touch down like Compose's
     `clickable`. Phone recordings showed an alpha25 bug: the ripple subtracts the component's
     position twice, so its centre is shifted up/left by the component's position (only a sliver
     on lower tiles); owner kept it anyway until alpha26, whose compositional default fixes it
     (remote-compose.md behavior 27; upgrade playbook step 5).
168. **Logo removed from App Settings** (2026-12-10, owner: compose-cast is for Android developers,
     who set their app's icon themselves): the upload, `GET /admin/settings/logo` and
     `AppKeys.LOGO` are gone; the logo was only stored, never shown outside the settings page
     ([ADR 0045](decisions/0045-no-logo-in-admin-settings.md)).
169. **Kobento review** (2026-12-11, owner asked what to borrow from github.com/kobento): it is
     the renamed `camaelon/remotecompose-experiments` (C++/TS engines, inspector, `json2rc`, MCU
     players, hosted MCP). From the source: the C++ engine still doesn't paint `LAYOUT_IMAGE`, and the TS
     player does (remote-compose.md → Community players). No code or dependency taken; two ideas
     queued as `later`: T-076 (headless `remote-core` layout check of every document, as their
     `java-layout.sh` does) and T-077 (host values panel in the admin phone preview, as their
     playground's `createHostApi` panel does).
170. **T-064 Gradle 10 readiness, partly** (2026-12-11): `preview-renderer` no longer uses the
     deprecated `by configurations.creating` / `by tasks.registering` (`2e07fcc`). The remaining
     warning comes from detekt 1.23.8 itself (`ReportingExtension.file`). No stable detekt 2.x
     exists yet (only `2.0.0-alpha.8`, built for Kotlin 2.5.0), so T-064 is blocked and T-063
     is `ready`.
171. **T-063 split; admin assets vendored** (2026-12-12, owner: keep only the cheap part with a
     direct effect): HTMX 2.0.11 and CodeMirror 5.65.21 (16 files, each matching the templates' SRI
     hash) are in `server-admin/.../admin-assets/vendor/` and served at `/admin/assets/vendor/**`
     with an immutable cache; `unpkg.com` is gone from the CSP
     ([ADR 0046](decisions/0046-vendored-admin-assets.md), amends 0012/0037). Exception: the
     interactive Wasm preview proxy still fetches its player server-side. `AdminVendorAssetsTest`
     + Playwright "panel works with the internet cut off". Inline JS → files and a strict
     `script-src` moved to T-078 (`later`). Next: T-018 (resumes).
172. **T-079 planned: phone authoring chat with A2UI** (2026-12-12, owner's idea): the Preview app
     gets a chat (editor login, AI turns save drafts shown as RC, explicit Publish). A2UI is used
     only for the chat controls; screens stay Remote Compose
     ([ADR 0047](decisions/0047-a2ui-only-for-the-authoring-chat.md)). Owner: before T-018
     (paused after its step 1), Preview app only, editors only, http login only with
     `COMPOSECAST_ADMIN_ALLOW_HTTP`. Next `ready`: T-079.
173. **T-079 step 1: A2UI spike → go** (2026-12-12): sources of `androidx.a2ui` `1.0.0-alpha03` read,
     facts in [a2ui.md](a2ui.md) (artifacts, v0.9 wire format, client API, `ChildList` shape). The
     basic Material catalog is enough; cost: Compose 1.13 alpha in the Preview app only. Next: step 2
     (server mobile API).
174. **T-079 step 2: phone authoring API** (2026-12-12): `/admin/api/mobile` in `server-admin`
     (`MobileApi.kt`, `MobileChat.kt`): login → bearer token (same `sessions` row and rules as the
     panel; viewers refused), screens list/create, AI chat with history stored on the server
     (`server-store` `screen_chat_turns`, schema v4, one conversation per screen and user), guarded
     undo, explicit publish. A2UI v0.9 controls built by the server (`ChatA2ui.kt`: suggestions,
     Undo, Publish). The AI turn and undo moved out of `ScreenAiPages` into `ScreenAiTurn.kt`, shared
     by the panel and the phone. Next: step 3 (`app-authoring` in the Preview app).
175. **T-079 done: create and publish screens from the phone** (2026-12-12): new module
     `app-authoring` (Preview app only, via a new `app-shell` hook `ShellExtension`): sign in, screen
     list, chat. Owner on the emulator: "like opencode", every agent message with its own version of
     the screen, not screenshots, more A2UI → [ADR 0048](decisions/0048-agent-turns-as-a2ui-surfaces.md):
     each agent turn is an A2UI surface in our catalog `urn:composecast:a2ui:chat:v1` with
     `ScreenPreview` playing that turn's Remote Compose document (`…/turns/{turn}/document`, schema v5).
     A2UI needs compileSdk 37.1 (plugin sets it for previews); branded apps' dex checked for A2UI.
     Maestro `app-preview/maestro/authoring.yaml` passes on the emulator. Next: T-018 (resumes).
176. **T-079 review hardening + full A2UI lifecycle & clarifying questions** (2026-12-13): fixed 5
     review items (`TurnPreview`/`FullPreview` error state + retry, `Dispatchers.IO` for
     `turnDocument`, `RequireBearer` rejects demoted viewers on all routes, `documents.clear()` on
     sign-out, `ApiJson` for error bodies); switched `ChatControls` to a long-lived
     `A2uiMessageProcessor` per screen updating surfaces in place via `updateComponents`; added
     interactive A2UI clarifying questions (`ChoicePicker` chips + `TextField` + `updateDataModel` +
     path-bound `answer` event) for ambiguous prompts in the phone authoring chat.
177. **T-018 done: Canvas progress, bar/area charts, star rating, themed gradient modifier**
     (2026-12-14): completed T-018 after step 1 (`progress`, `2ee3475`) — added `chart` (`bar` +
     `area` with `remoteFloatArray` for live updates and evenly sampled labels ≤ 6), `rating`
     (5-point star path with `clipRect` half stars), and `modifier.gradient` (`linear`/`radial`,
     2–4 stops) using RC alpha25's `List<RcColor>` gradient overloads (themed brand stops switch
     live in Light/Dark, verified by `GradientThemeTest`) painted via `CanvasOperations` +
     `drawComponentContent()` inside a clipped `Box`. Updated `charts` demo screen + phone/tablet/dark
     goldens, admin palette/forms/AI prompt, and `docs/remote-compose.md` behavior 30. Next `ready`:
     T-017.
178. **iOS Preview darkTheme + T-017 done: on-device tabs, switch, checkbox, radioGroup, segmented**
     (2026-12-14): wired `@Environment(\.colorScheme)` into `RemoteComposePlayerView` in
     `examples/ios-preview` (`7ed4a6d`) so Light/Dark switches live on iOS too. Completed narrowed
     T-017: `tabs`, `switch`, `checkbox`, `radioGroup`, `segmented` via `StateLayout` (branch 0 =
     initial state, behavior 8) with optional `controls` syncing to `screen.values` in the same
     `onClick { setValue(...) }` so dynamic texts and `Action.Event` observe the toggled value with
     zero network requests. Added `controls` demo screen + light/dark goldens + `StatefulControlsTest`
     + Android Maestro & iOS Simulator verification. Next `ready`: T-020.
179. **Phone chat & dark toolbar fixes** (2026-12-14): (1) `NumberListStringSerializer` in `protocol`
     so `Chart.values` and `Sparkline.values` decode both comma-separated/binding strings and JSON
     number arrays (`[120, 150, 180]`) while encoding canonically as strings, plus clarified
     `ScreenAi.kt` prompt; (2) dark-mode `TopAppBar` in `app-shell` and `app-authoring` uses dark
     `surface`/`onSurface` instead of the lifted `darkPrimary`, with matching dark status bar icons;
     (3) failed AI chat turns in `MobileChat.kt` / `ChatA2ui.kt` now show an `Undo` action that
     dismisses them without touching the saved draft, and failed turns are excluded from
     `modelHistory()` so broken JSON never poisons subsequent turns.
180. **Phone chat: "Fix errors"** (2026-12-17, owner: screen `hive-mind` kept failing with
     "Unexpected JSON token at offset…" and no message could fix it). Cause: `modelHistory()` dropped
     every failed turn, so the model never saw why its answer was refused. Now the newest failed turn
     (not undone) goes to the model with the server's problems appended; its A2UI card has a
     **Fix errors** button (`suggest` event, text = the problems, `ChatA2ui.fixMessage`); decoder
     problems lose the meaningless offset and the "JSON input" dump (`readableProblem`).
     Server-only: the app already sends `suggest` texts. Docs: `docs/mobile-api.md`.
181. **AI lessons** (T-080, [ADR 0050](decisions/0050-ai-lessons-approved-by-people.md), owner
     2026-12-17). Error analysis of 11 refused phone-chat turns: 10 were the prompt and the protocol
     disagreeing (`gauge`/`progress` `value` as numbers, `{{brand.*}}` in custom `args`) → T-081 for
     the owner. After a turn fixes a refused one the AI proposes a lesson (one rule per error
     signature `<type>.<field>`, optional protocol change suggestion); the author approves it on the
     A2UI card in the chat, editors also in Settings → AI lessons; approved lessons (≤ 20, least used
     replaced) go into every screen prompt, with uses/repeats counted. `ai_lessons` = schema v6.
182. **Navigation targets in the AI chat** (T-082, [ADR 0051](decisions/0051-ai-creates-empty-navigate-targets.md),
     owner 2026-12-17): the screen prompt lists the app's screens; in the phone chat the AI asks
     which screen a tap opens (chips + "New empty screen" + a name); `newScreens` become empty
     unpublished drafts designed in their own chat; undo removes them while untouched; new links
     to unknown screens are refused. Verified with Maestro `navigation.yaml` on the emulator.
183. **Inspiration photos in the phone chat** (T-083, [ADR 0052](decisions/0052-inspiration-images-in-the-phone-chat.md),
     owner 2026-12-17): a photo picker button in the Preview app's message field; the app shrinks the
     photo to 1280 px and sends it with the message (or alone); the server checks the file signature,
     keeps it with the user turn (`screen_chat_turns.image`, schema v7), serves it back at
     `…/turns/{turn}/image` for the bubble and sends only the newest image to the model. Verified with
     Maestro `image.yaml` on the emulator.
184. **Switches no longer blink** (2026-12-17, owner: the switch on screen `radisson` blinked on
     every tap). Cause, read in the alpha25 sources: `StateLayout` cross-fades its branches with every
     component's default `AnimationSpec` (300 ms fade out + fade in), so the old and the new copy of
     the control showed half transparent and offset. `Stateful.kt` `instantSwap()`
     (`animationSpec(animationId = 0)`) on the branches of switch, checkbox, radioGroup and segmented;
     goldens unchanged (first frame identical). Emulator: screen recording frame by frame, before =
     ~9 overlapping frames, after = one clean change per tap. RC behavior 32 in `docs/remote-compose.md`.
185. **The switch slides like a Compose `Switch`; toggles no longer break the layout** (2026-12-18,
     owner: the switch on screen `components-demo` should animate like in Compose). Checked first how
     Google does it: Wear `remote-material3` alpha18 `RemoteSwitchControl` draws the switch on a
     canvas from one animated progress float. `renderSwitch` now does the same: a named float per
     switch in `global { }`, one `Canvas` over the `StateLayout` (thumb x lerp, track color
     `ColorExpression` between the theme's outline and active colors), the branches keep only click
     + semantics. Found on the way: `445c63c`'s `animationSpec(animationId = 0)` made every control
     branch the same shared element, so one toggle resized the segmented control and collapsed the
     button below (on `main` too). Replaced by unique shared-element ids on labels and spacers
     (`sharedAcrossStates`). RC behaviors 32 (rewritten) and 33 (anim on a bare variable, stale frame
     clock). `StatefulControlsTest`: the thumb passes in-between positions, and a toggle leaves the
     rest of the layout pixel-identical; both fail on the old code. Emulator: controls screen frame
     by frame (switch, checkbox, radio, segmented).
186. **Animated checkbox and radio; the switch row drops its ripple** (2026-12-18, owner). Ported
     from Wear `remote-material3` `RemoteSelectionButton`: the checkbox fills (paint alpha) while its
     border takes the active color and the tick draws itself stroke by stroke; the radio ring takes
     the active color and the dot grows from the center (the previous one shrinks). Progress floats
     are expressions in `global { }` so every `StateLayout` branch's canvas draws the same running
     animation. The switch row has no ripple any more; the thumb grows 22 → 26 dp while pressed,
     like Compose M3, which also wakes the player's frame clock before the click (without it the
     slide jumped even on a 120 ms press). RC behavior 33 extended. Tests: `StatefulControlsTest`
     checkbox fill / radio dot size pass in-between values (fail on the previous commit),
     `StatefulRenderTest` no ripple on the switch. Emulator: frame by frame for all three.
187. **Tabs and segmented controls animate their selection** (2026-12-18, owner). The tab indicator
     is one shared canvas line whose 2 dp indicator slides to the selected tab (Compose `TabRow`);
     the segmented control's pill is drawn behind the labels (`canvasOperations` +
     `drawComponentContent()`) and slides to the selected segment. Label colors are
     `ColorExpression`s in `global { }` that follow the animated position, so a label turns active
     as the indicator reaches it (one font weight, W600, so the label is the same element in every
     branch). Tab bodies swap at once (`visibilityDuration = 1 ms`; one overlapping frame can still
     show). RC behavior 33 (e)–(g). Tests: `StatefulControlsTest` tab indicator / segment pill pass
     in-between positions (fail on the previous commit); `controls` goldens re-recorded (label
     weight). Emulator: frame by frame.
188. **Segment and tab labels no longer flash grey** (2026-12-18, owner: "Month flashes when picking
     Day"). The label color followed the pill linearly over a whole segment, so a label the pill
     had already left stayed grey for a few frames. It now switches as the pill passes the label's
     middle (`labelColors`: full at <= 0.4 segment, idle from 0.6). Checked on the emulator frame by
     frame; Robolectric frames are too coarse to tell the two apart, so no new test.
189. **Expressive button; touch-started animations play** (2026-12-18, owner: a separate button type
     that morphs on press instead of a ripple, from Wear `remote-material3` `RemoteRoundButton`).
     `button` `variant: expressive` (protocol, DSL, JSON format, screen AI prompt; the admin form
     lists enum values by itself): filled colors on a pill drawn by `canvasOperations` whose corner
     radius animates to 8 dp while pressed (`onTouchDown`/`Up`/`Cancel` → a named float, animated in
     `global { }`), no ripple (`applyAction(…, ripple = false)`). The press first jumped: the RC
     player records touch actions with a stale clock (behavior 33c). `sdk-android` `FreshClockPlayer`
     refreshes it on touch down by reflection (ADR 0053, R8 keep rule, off under Robolectric); this
     also makes the switch slide on an instant tap. Demo: screen `components` (golden re-recorded).
     Tests: `ExpressiveButtonTest` (a pill at rest; the press is checked on the emulator,
     with logcat of the animated value), `StatefulRenderTest` (no ripple, press variable).
190. **Stepper and segmented indicators** (2026-12-18, owner: points 4 and 5 of the Wear
     `remote-material3` list). `stepper` (protocol, validation, DSL, JSON format, admin palette
     "Controls" + form help, screen AI prompt): round tonal minus/plus buttons around the number;
     a click writes `min(v + step, max)` / `max(v - step, min)` to the screen value on the device
     (behavior 34a), the button at the end of the range fades to 0.38, a press morphs it toward a
     rounded square like the expressive button. `gauge`/`progress` `segments`: the ring or bar in
     parts with gaps, segment `i` filled to `clamp(f · n − i, 0, 1)` (Wear
     `RemoteSegmentedCircularProgressIndicator`), animated when bound to a screen value. Fix found
     on the way: screen values were `remoteFloat(default)`, which shares its id with every equal
     constant, so a switch with `controls` on a value defaulting to 0 also moved the canvases'
     zeros; they are named floats now (behavior 34b). Demo: screen `interactive` (golden
     re-recorded). Checked on the emulator (step, clamp at both ends, fill animation, faded
     buttons). Tests: `StepperTest` (player: 4 → 4.5 → stops at 5 → 4.5), `StepperRenderTest`,
     `ScreenValuesTest`, `PaletteTest`.
191. **Button group** (2026-12-18, owner: point 3 of the Wear `remote-material3` list).
     `buttonGroup` (protocol: 2..5 buttons only; DSL; JSON format; admin palette "Content" with a
     two-button starter; screen AI prompt): the buttons share the row's width as width expressions
     (`componentWidth()` read inside the row, behavior 35) and a press grows the pressed one by 24 dp
     from its neighbors (an end one takes it from its one neighbor), fast in and slow out, as Wear
     `RemoteButtonGroup`. Demo: screen `components` (golden re-recorded). Checked on the emulator
     (middle and end press, a screen recording measured frame by frame). Tests: `ScreenValuesTest`
     (validation), `StepperRenderTest` (width expressions written, press variables).
192. **Preview app: brand colors & new screens pinned at top** (2026-12-18, owner). Added light/dark
     brand color editing in the Preview app (`BrandColorsScreen`, `/admin/api/mobile/brand`,
     `BrandTheme`, live preview + swatches, admin-only save that rebuilds screens). Newly created
     empty unpublished screens (e.g. added by the AI as navigate targets from a chat) now return
     `isNew: true`, are listed at the top of `/admin/api/mobile/screens` (newest first), and are
     highlighted in the Preview app with a **New** badge, tinted row and "empty, tap to design"
     subtitle until designed or published. Verified on the emulator (`navigation.yaml`).
193. **T-020 on-device dynamic values** (2026-12-18, [ADR 0054](decisions/0054-device-dynamic-values.md)):
     live clock & date (`{{device.now | date:'…'}}`), live countdown (`{{device.now | countdown:'…'}}`
     via `IntegerExpression` over `Rc.Time.INT_EPOCH_SECOND` in `global { }` so frame 1 measures
     without clipping and avoids float32's 194-day precision limit, with `TimeAttribute` fallback
     post-2038), formatted numbers (`number[:decimals[:'us'|'eu'|'space']]` via RC `TextFromFloat`
     and `Binder`), per-field light/dark colors (`{ "light", "dark" }` → deduplicated `ColorTheme`
     in `Global`, `ColorSerializer` keeping `PrimitiveKind.STRING` descriptor for admin forms), and
     responsive `modifier.showIf` (`FloatExpression` `ifElse` in `global { }` driving
     `ComponentVisibilityOperation`, combined with `visibility` and spacing spacers). Also fixed
     `boxModel` skipping redundant `defaultWidth = Fill` when `weight` is set on a row child, and
     added optional `clock: java.time.Clock?` on `ScreenDocument.fromBytes` for deterministic
     time-dependent screenshots/tests. Demo `dynamic` screen (+ `examples/demo/screens/dynamic.json`),
     goldens `dynamic.png`/`dynamic-dark.png`/`dynamic-tablet.png`, `DynamicValuesTest`, and verified
     on the API 37 emulator (clock + countdown ticking 5 s with zero HTTP requests, `uimode night yes`
     switching themed colors live). RC behavior 36 recorded.
194. **T-019 gestures and visual effects** (2026-12-19, [ADR 0055](decisions/0055-gestures-haptics-and-effects.md)):
     `modifier.longPressAction` / `doubleTapAction` (RC `onLongClick` / `onDoubleClick`, bound like
     `action`), `modifier.haptic` sent as a `haptic:<kind>` host action before each gesture's action
     and performed by `sdk-android` (RC `performHaptic` is not an action operation, so it can't run in
     a click), `modifier.ripple: false` (one ripple per component otherwise), and effects `alpha`,
     `rotation`, `scale`, `translate`, `offset`, `zIndex` as the outermost modifiers (`translate` +
     `offset` fold into one shift: an RC `offset` without a layer, the layer's pixel translation with
     one, so the RenderNode does not clip it). Admin forms: gesture fields in *Behavior & Interaction*,
     new *Effects* section. Demo `effects` (+ JSON), goldens `effects.png`/`effects-dark.png` painted
     twice like a device (`zIndex` and layer expressions read the previous paint), `GesturesTest`,
     `GesturesRenderTest`, `HostActionsTest`, Maestro `gestures.yaml`. Emulator (API 37): tap,
     long-press, double-tap (`tap` then `double-tap`) and button long-press vs tap reach the action
     router, each with its haptic logged. RC behavior 37 recorded.
195. **T-021 RC text input & player-version capability gate** (2026-12-19,
     [ADR 0056](decisions/0056-text-input-and-rc-version-gate.md)): `Component.TextField`
     (`textField`) backed by RC alpha25 `TextInputLayout` (op 60) and named `input:<name>` strings
     in `global { }`, live `{{inputs.<name>}}` mirroring in `Text` and `Action.Event`, and
     on-device `{{inputs.<name>}}` param resolution in `sdk-android` (`HostActions.kt`,
     `ComposeCastScreen.kt`). Server capability gate (`RcVersion`, `ScreenDefinition.requiredRcVersion()`,
     `RenderContext.playerVersion` from `X-Composecast-Player-Version`): rejects alpha23 and legacy
     `"1.0"` players with HTTP `426` on `TextField` screens while keeping baseline screens
     compatible. Admin palette (`Controls` → `textField` with auto-unique name), form help, and AI
     prompt updated. Demo `search` screen (+ `examples/demo/screens/search.json`), goldens
     `search.png`/`search-dark.png`, `TextInputTest` (`protocol`, `compat-tests`),
     `TextInputRenderTest`, `RoutingTest` 426 check. `CustomComponent` native views deferred until
     a real integration needs one (ADR 0040). RC behavior 38 recorded.
196. **Remote Compose alpha25 → alpha26, rc-players 4.7.0 → 4.16.0** (2026-12-19, owner's request):
     catalog bump only, no renderer or SDK change (the creation DSL we use is unchanged; the release
     keeps the legacy `ENFORCE_CONSTRAINTS` measure default, the compositional engine is opt-in).
     Re-checked every playbook fact in the published sources jars (remote-compose.md "alpha25 →
     alpha26"; ADR 0004 table holds; ADR 0053 still needed: the touch clock is still stale). The
     alpha26 player paints its first frame before the measured layout is applied, so the screenshot
     tests now paint twice like a device (behavior 39; all goldens unchanged) and
     `AnimatedVisibilityTest` polls both clocks. rc-players: admin interactive Wasm preview
     (`RC_PLAYER_VERSION`, npm dist unchanged in API) and the iOS sample (bare tag `4.16.0`, builds
     with `xcodebuild`), both on RC alpha26 like the server. Emulator (API 37): Maestro `smoke`,
     `layouts`, `live`, `gestures`, visibility toggle, switch quick tap (slides), ripple low on
     `main` (still misplaced, behavior 27). **Found on the way, fixed separately:** since T-021
     (`49392ed`) every action tap on a device disabled the RC player (black screen with a red
     triangle): `HostActions.INPUT_PLACEHOLDER` ended in a bare `}}`, which Android's ICU regex
     rejects (`ExceptionInInitializerError`) while the JVM, and so Robolectric, accepts it; braces
     (and `Binding.STEP`'s `]`) are escaped now.
197. **T-085 spike: lists of on-device data** (2026-12-19, owner's address book idea: contacts only
     in the phone's database, everything rendered with RC). An RC document can call the app (host
     actions) but cannot pull a list from it: the player has no list setter and RC has no lazy list.
     The spike bound N cards to 3·N indexed `USER:` host variables filled by the SDK sample. It works
     end to end on the emulator (in-place fill and single-row update, event with the row index,
     `wrap` text re-measures). Cost grows with rows, not variables: 200 rows scroll at p90 38 ms,
     and 500 rows jank (static text too). Robolectric does not re-measure host-bound `wrap` text
     (behavior 40). Design (host lists + `repeat`, window ≤ 200, paging/search on the device,
     host-driven `showIf` still to verify) in [T-085](tasks/T-085-host-lists-local-data.md).
198. **T-085 host lists: server-driven lists of on-device data + address book demo** (2026-12-19,
     owner: contacts only on the phone, list rendered by RC, forms for PL/FR/NL with everything a
     parcel needs) → [ADR 0057](decisions/0057-host-lists-for-on-device-data.md). `host` gains
     `"type": "list"` (`fields`, `size` ≤ 200); `repeat` over `host.<list>` expands in the Binder to
     `size` rows of `USER:<list>_<i>_<field>` cells, each shown while `<list>__count > i` through the
     new `showIf.host` (`hostAtLeast`/`hostBelow`, a `FloatExpression` in `global { }`). Validation
     keeps item values on the device (no filters, no list fields in actions: `{{$index}}`).
     `ComposeCastHostState.setList`. Demo screens `contacts`, `contact-new-{pl,fr,nl}` (recipient,
     phone, street, house number, apartment / line 2 / addition, postal code, city) and
     `contact-detail` (shipping label in the country's order); the SDK sample's Contacts tab keeps
     contacts in memory, validates per country and shows errors via host variables. Emulator: 200
     rows p90 42 ms (debug), 3 → 200 → 0 rows in place, Maestro `address-book.yaml` green, and the
     server log shows no contact values. Robolectric does not re-lay out after host sets (behavior
     40): tests set values before the first frame.
199. **T-085 follow-up: address-book validation rules come from the server** (2026-12-19, owner).
     The `saveContact` event of each `contact-new-*` form carries `rule.<field>` (regex for the
     trimmed value) and `error.<field>`. The sample's generic `FormRules` replaced its per-country
     regexes, so a new country or rule is a server change only. Verified: `ContactRulesTest`, Maestro
     `address-book.yaml`, and on the emulator a message edited in `examples/demo` showed in the app
     without rebuilding it (data-dir reload).
200. **App template = Hello World Android app with the SDK; CI renderer fix; v0.17.0** (2026-12-19,
     owner) → [ADR 0058](decisions/0058-app-template-is-a-plain-android-app.md). `distribution/android-app/`
     is now a plain Android project: version catalog, AGP + Compose, `sdk-android`, one `MainActivity`
     with `ComposeCastFlow` on `main`, its own Gradle 9.6.0 wrapper, `-PserverUrl` for debug. The
     plugin + properties template moved to `distribution/android-app-no-code/` (version 0.17.0,
     wrapper added); the SDK sample got a wrapper and 0.17.0. The Release workflow attaches
     `android-app.zip` / `android-app-no-code.zip` with the tag's version
     (`scripts/package-app-templates.sh`). `verify-sdk-consumer.sh` builds a copy of the template
     with its own `./gradlew`; a copy built against the published 0.17.0 showed "Hello World" from
     the v0.17.0 server image on the emulator. Earlier the same day: the preview-renderer CI job
     (red since T-020: exact PNG height of the demo `main`) now checks width + a height range
     (`b53dd0c`), and v0.17.0 was released (host lists, address book).
201. **App template opens the server's home screen** (2026-12-19, owner: a screen set as home in the
     admin did not show). `MainActivity` started at the fixed id `main`; it now reads `/brand`
     `homeScreen` once (back stack empty, so rotation keeps its place) and falls back to `main`.
     Emulator: the template showed `home` from the owner's `address-book-server` (v0.17.0).
202. **Phone preview on by default** (2026-12-19, owner: a fresh address-book admin had no preview)
     → [ADR 0059](decisions/0059-phone-preview-on-by-default.md). The compose file starts
     `preview-renderer` without a profile (`scale: ${COMPOSECAST_PREVIEW_RENDERER:-1}`), the server image
     sets `COMPOSECAST_PREVIEW_RENDERER_URL`, and `COMPOSECAST_PREVIEW_RENDERER=0` turns both off. An
     unreachable renderer shows its address and both fixes in the frame. `verify-docker.sh` checks
     the compose defaults.
203. **MCP tools for agents** (2026-12-19, owner; T-084, [ADR 0060](decisions/0060-mcp-tools-for-agents.md)):
     new module `server-mcp` on the official Kotlin MCP SDK 0.16 (stateless Streamable HTTP, JSON
     responses) mounted by `server-admin` at `/admin/api/mcp`. Admin → **Agents** creates personal
     agent tokens (`agent_tokens`, schema v8: SHA-256 only, role ≤ own, expiry, last use, revoke).
     Tools: format, screens, components, brand, validate, render (phone PNG), save draft, phone
     preview link, publish; data sources stay server-side (hidden, always kept). Spike finding: Ktor
     refuses `ContentNegotiation` on application **and** route, and moving the app's to the routing
     root broke `StatusPages` answers (406), so the MCP route serializes its JSON-RPC itself. Guide: [guides/mcp-agents.md](guides/mcp-agents.md).
204. **Agents page** (2026-12-19, owner): AI Assistant, AI Image Generation and AI lessons moved
     from Settings to **Agents** (`/admin/agents`, `AgentsPages.kt`, `agents.ftl`) next to the agent
     tokens; everyone reads it, admins change the providers (`POST /admin/agents/ai`), editors decide
     lessons and create tokens. Settings keeps app, brand and debug mode, and saving it no longer
     touches the AI keys. `/admin/tokens` (v0.18.0) redirects to `/admin/agents#tokens`.
205. **Native toolbar and bottom navigation from the server** (2026-12-20, owner; T-086,
     [ADR 0061](decisions/0061-native-app-chrome-toolbar-and-bottom-navigation.md)): screens get
     `toolbar` (navigation icon, up to 3 icon actions, hidden) and `bottomBar: false`, sent as the
     `X-Composecast-Screen-Chrome` header (in the ETag), never in the RC document; one
     `NavigationConfig` per app at `GET /navigation` (`navigation.json`, admin **Navigation** page, MCP
     `get_navigation`/`set_navigation`), checked with the registry. Icons from a 42-name catalog;
     `sdk-android` maps them to bundled vectors (`ComposeCastIcons`, R13 now allows
     `material-icons-core`) and adds `getNavigation()`, `ScreenDocument.chrome`, `ComposeCastTabs`
     and `ComposeCastNavigator.perform`. The address book draws a Material 3 `TopAppBar` and
     `NavigationBar` from them.
206. **The Preview app and no-code apps draw the server's chrome** (2026-12-20, owner; T-087,
     [ADR 0061](decisions/0061-native-app-chrome-toolbar-and-bottom-navigation.md)): `app-shell` shows
     each screen's toolbar (navigation icon, actions; the shell's icons in a ⋮ menu next to them) and
     the bottom navigation with one back stack per tab; a screen may hide its toolbar
     (`"toolbar": {"hidden": true}`), the Preview app then keeps its controls behind a floating ⋮.
207. **The admin phone preview draws the toolbar and bottom navigation** (2026-12-20, owner; T-088,
     [ADR 0061](decisions/0061-native-app-chrome-toolbar-and-bottom-navigation.md)): the visual
     editor's phone frame shows the screen's top app bar and the app's tabs in HTML around the
     rendered PNG (`phone-chrome.json`), with the SDK's icon vectors as SVG paths (`chrome-icons.json`,
     kept equal by `ChromeIconsSvgTest`).
208. **Toolbar and bottom navigation in the interactive preview** (2026-12-20, owner; T-088): the
     Wasm player's frame draws the same bars as the static phone image; the player gets the phone's
     height minus the bars (restarted when a save shows or hides one), and both frames follow
     Light/Dark (`data-chrome-theme`).
209. **Toolbar and tabs on the screens list's thumbnails** (2026-12-20, owner; T-088): every screen
     card's thumbnail is a small phone with the screen's toolbar (navigation icon, actions, a line for
     the title) and the app's tabs, computed with the list (`thumbChrome`).
210. **Several apps per server, designed** (2026-12-20, owner): one server holds several apps of one
     team, like apps on a Google Play developer account; each app under `/{slug}`, the default app also
     at the root, public `GET /apps`, roles per app, agent tokens per app, app picker in the Preview
     app's Settings ([ADR 0062](decisions/0062-several-apps-per-server.md), supersedes mission
     principle 4). Tasks T-089 → T-093 queued before T-022.
211. **Apps in the admin database** (2026-12-20; T-089,
     [ADR 0062](decisions/0062-several-apps-per-server.md)): schema v9 (`MigrationV9`, table rebuild
     with `PRAGMA foreign_keys = OFF` + `foreign_key_check`) adds `apps` (`apps.name` = single source
     of truth), `app_members`, `server_settings` (`ai.*`, `admin.debugMode`) and `app_id` on every
     per-app table (`ai_lessons` stays server-wide); `AppStore`, `AppSlug`, `ServerSettingsStore`, and
     `forApp(slug)` views on every per-app store; callers wired to the default app with no visible
     change yet.
212. **Serve every app under `/{slug}` and `GET /apps`** (2026-12-20; T-090,
     [ADR 0062](decisions/0062-several-apps-per-server.md)): `LiveScreens` holds a lazy `AppSlot` per
     slug (`LiveScreens.fromStore`), `LiveScreenHub` keys feeds by `(appSlug, id, context)`,
     `PreviewScreens` isolates draft previews per `(owner, appId, screenId)`, `Routing.kt` mounts
     `appRoutes` at both `/` (default app) and `/{slug}` (screens, live WS, debug, brand, navigation,
     connect, media), and `GET /apps` returns `List<PublicApp>` (`protocol`).
213. **Apps in the admin panel and roles per app** (2026-12-20; T-091,
     [ADR 0062](decisions/0062-several-apps-per-server.md)): `/admin` always opens `/admin/apps`
     (cards with QR to `/{slug}/connect`, thumbnails with chrome, create empty/template, make default,
     delete with slug confirmation including the last app); all app pages live under
     `/admin/apps/{slug}/…` with the app's name and a back arrow in the header (owner 2026-12-20: no switcher) and legacy redirects from old URLs;
     central `AppContext`/`RequireApp` gives everyone default read-only access and enforces per-app
     `editor`/`admin` roles; server-wide AI providers, AI lessons and `admin.debugMode` move to
     `/admin/server`; `DraftUndoHistory` is keyed by `(appId, screenId)`.
214. **Multi-app MCP and phone authoring chat** (2026-12-20; T-092,
     [ADR 0062](decisions/0062-several-apps-per-server.md)): per owner decision, MCP agent tokens
     stay shared per server (`/admin/agents`, never deleted with an app); `list_apps` reports every
     app and the token's effective role (`min(token, app role)`), and every app-scoped MCP tool
     accepts an optional `app` slug (default = server default app) with per-app write checks;
     `/admin/api/mobile` authenticates at the server root (`POST /login` and `GET /me` return
     per-app roles), scopes screens/chat/brand under `/apps/{slug}/…` (with default-app aliases and
     `403 read_only` for viewer-only apps), and keeps AI lessons server-wide; `ShellExtension` and
     `app-authoring` split `serverRootUrl` and `appSlug` so switching apps keeps the session and
     shows a read-only banner on viewer-only apps.
215. **Choose the app in the Preview app** (2026-12-20; T-093,
     [ADR 0062](decisions/0062-several-apps-per-server.md)): `PreviewAppResolver` (`app-shell`)
     probes `GET /apps` to split linked (`/{slug}/connect`) or typed URLs into
     `(serverRootUrl, appSlug)` with fallback for older single-app servers and an empty state when a
     server has 0 apps; `PreviewServerStore` remembers the chosen app per server root;
     `PreviewSettingsScreen` lists the server's apps and switches cleanly (`key(clientUrl)`) while
     passing `serverRootUrl` + `appSlug` to `ShellExtension` so the authoring chat stays signed in;
     branded apps (`app.preview=false`) stay pinned to one fixed URL and never probe `/apps`.
216. **Multi-app review fixes** (2026-12-20; after T-089…T-093,
     [ADR 0062](decisions/0062-several-apps-per-server.md)): the phone chat now builds an
     `AppContext` per app (`appContextFor`), so the screen AI no longer read the default app's custom
     components and wrote generated images into the default app's media; `server-app` seeds files
     only into a database it just created (`StoreDatabase.createdFresh`), which fixes a startup
     crash with 0 apps (apps foreign key) and stops the demo from being re-imported into an emptied
     default app; the Preview app stores a resolved `/{slug}` link as its server root (the app
     chosen in Settings wins on restart, Maestro `switch-app-link.yaml`), keeps the remembered app
     when `/apps` is unreachable and retries in the background; server roles are `viewer`/`admin`
     only (a global `editor` edits nothing, per §8); agent tokens lost their unused `app_id`
     scoping; `MigrationV9` checks foreign keys before its commit and reads the brand name as JSON;
     `AppStore` caches the apps list; `/admin/apps` warns that the default app is also served at
     the server root.
217. **Apps list 500 fix** (2026-12-20; after T-091, v0.24.1): `admin/apps.ftl` read
     `toolbarShown`/`navPath`/`actionPaths`/`iconPath`, keys `thumbChrome()` never had, so
     `/admin/apps` answered `internal error` whenever an app's home screen had a toolbar and the
     phone preview was on; it now uses `toolbar`/`navigation`/`actions`/`icon` like `screens.ftl`,
     covered by `PhoneChromePlaywrightTest`.
218. **Admin header and menu by context** (2026-12-20; owner, after T-091): the side menu inside an
     app shows only that app's pages, server-wide Agents, Server and Users only on the apps list and
     their own pages; the header keeps the compose-cast admin logo and adds where you are: `Apps`,
     or a back arrow to all apps plus the server page's name or the app switcher; the Create app
     form's slug hint moved under the row so the fields line up; Settings and Server texts now say
     agent tokens are server-wide.
219. **AI settings on Agents** (2026-12-20; owner, after T-091): the AI providers form
     (`admin:agents.ai`, `admin:agents.ai-image`, `POST /admin/agents/ai`) and AI lessons
     (`admin:agents.lessons`, `/admin/agents/lessons/{id}/approve|delete`) moved from
     `/admin/server` to `/admin/agents`, where the editor's "set up AI" links already pointed;
     Server keeps debug mode only. Deleting an app is a trash icon with a confirmation dialog and
     the app card's QR fits its box. Inside an app the header shows just its name (no switcher)
     and the side menu drops Apps too: the back arrow or the logo lead to the apps list.
220. **MCP builds whole apps** (2026-12-20; T-094, [ADR 0063](decisions/0063-mcp-builds-whole-apps.md)):
     new tools `create_app` (admin token of a server admin, empty or from a template), `set_brand`
     (app admin; the name renames the app), `set_home_screen`, `get_component` / `save_component` /
     `publish_component`, `list_media` / `add_media` / `copy_media`, and `get_brand(full)`, all
     through the panel's own checks and publishing; `MediaStore.list()`. Deleting apps and data
     sources stay panel-only. Prompted by moving InPost and the Address book into their own apps,
     which earlier had to go straight into the database.
221. **Deleting in one app deleted in every app** (2026-12-20; fix after T-089): inside Exposed's
     `deleteWhere { }` the table is the receiver, so `ScreenStore.delete` / `deleteRevision` and
     `MediaStore.delete` compared the table's `app_id` column with itself and removed the row (and
     history, chat turns) with that id from **all** apps. Found when deleting the InPost screen from
     the default app also removed it from the `inpost` app (restored from a backup). They now
     compare with a local `app`; `ScreenStoreTest` / `MediaStoreTest` cover two apps sharing an id.
222. **MCP `delete_screen`** (2026-12-20; T-094 follow-up, owner): agents delete a screen of one
     app exactly like the panel (not the home screen or a navigation target; draft, history and chat
     turns go too, the same id in other apps stays). Same day the moved screens were removed from the
     default app (Allegro), which keeps `allegro2` and its tab screens.
223. **ios-preview draws the native chrome** (2026-12-20; T-086 follow-up, owner): the experimental
     iOS app (ADR 0041) reads `/navigation` (a SwiftUI `TabView`, one back stack per tab, reselect =
     back to the root) and the screen's title and `X-Composecast-Screen-Chrome` header (toolbar
     navigation icon, up to 3 actions as SF Symbols, `hidden`, `bottomBar: false`), like `app-shell`.
     Checked on the iPhone 17 Pro simulator with Maestro against a data dir with `navigation.json`.
     Found on the way: the demo `search` screen crashes rc-players 4.16.0 (`rcDownloadableFontRequests`
     throws), with or without this change.
224. **Demo app chrome + README** (2026-12-20; T-086 follow-up, owner): the demo (DSL `demoScreens()`
     and `examples/demo`) has a bottom navigation (`demoNavigation`: Home, Dashboard, Charts,
     Controls; `navigation.json`, `JsonScreensTest` keeps them equal), `main` toolbar actions
     (Search, Reload), a `dashboard` share action and `onboarding` with a close icon and no bottom
     bar. RC goldens unchanged (chrome is not in the document). README: a "Native toolbar and bottom
     navigation" table (Android emulator + iOS simulator screenshots in `docs/images/chrome/`), the
     iOS row retaken. Maestro: new `chrome.yaml`; `showcase.yaml` scrolls with `scrollUntilVisible`
     (the tab bar hid "Interactive").
     The iOS `search` crash (item 223) is rc-players: its Kotlin decoder has no codec for
     `LAYOUT_TEXT_INPUT` (opcode 60), and `rcDownloadableFontRequests`, called from Swift before the
     player, let that exception cross into Swift, where Kotlin/Native aborts. Fixed on the fork
     (`agent/fix-ios-search-crash`, not yet upstream): the font scan no longer throws; opcode 60 is
     decoded and played as a box (strict hosts refuse inputs with a hint, lenient ones play them).
225. **Authoring chat history trim & provider PII redaction warning** (2026-12-20; owner):
     investigated why an OpenRouter (`anthropic/claude-sonnet-5.5`) phone chat replied as if a
     short Polish message had been `[PERSON_NAME]` after a prior image turn. Confirmed dynamically
     against a local OpenAI stub that `compose-cast` sends the user's text verbatim; the literal
     `[PERSON_NAME]` token comes from OpenRouter's Sensitive Info / Presidio PII guardrail
     false-positiving on short non-English prompts at the gateway. Hardened the chat:
     `ComponentAiClient.chat` now drops leading non-user turns after `takeLast(MAX_HISTORY_MESSAGES)`
     so trimmed histories always start with a user turn, and `MobileChat` appends a diagnostic
     `event` note when a refusal/question reply cites a gateway redaction token the user never
     sent (`providerRedactionWarning`, documented in `docs/mobile-api.md`).
226. **Copyable chat messages in `app-authoring`** (2026-12-20; owner): every readable message in
     the Preview authoring chat (`ChatTranscript.kt`) can now be copied to the clipboard via
     `LocalClipboardManager`: a quiet copy icon button next to each user bubble and a small "Copy"
     text button under each agent turn that copies the turn's prose, with brief "Copied" feedback
     (`ic_copy.xml`).
227. **T-095 AI chat observability: per-turn traces & provider probe** ([task](tasks/T-095-ai-chat-observability.md),
     2026-12-20; owner): migration v10 (`MigrationV10.kt`, `SCHEMA_VERSION = 10`) adds
     `ai_turn_traces` (`AiTraceStore`: `append`, `attachTurn`, `list(appId?, limit)`), keeping v9
     apps, chat turns, lessons and tokens intact. `ComponentAiClient.chatMeasured` measures exact
     request bytes, message count and latency; `screenAiTurn` records a trace for both visual editor
     and phone chat turns (never storing user message bodies or raw provider payloads). Redaction
     detection (`PROVIDER_REDACTION_TOKENS`, `providerRedactionWarning` from `6c147fc`) moved to
     shared `AiTraces.kt`, keeping the phone chat event note and marking traces `redacted`. Added
     the `#traces` section + "Test provider" canary probe (`POST /admin/agents/probe` → `__probe__`
     row) on `/admin/agents`, and MCP tools `get_ai_traces` (viewer) and `ai_probe` (editor).
228. **Vertically centered single-line `TextField`** (2026-12-20; owner): the player places
     `TextInputLayout` content at the box top and paints the hint at the bound text's place, so a
     field taller than its text showed both at the top. `renderTextField` now wraps single-line
     content with an explicit dp height in a box-filling `Row(vertical = Center)`; the hint, the
     entered text and the editor overlay center together. Wrap/multi-line fields are untouched, so
     the demo goldens are unchanged ([remote-compose.md](remote-compose.md) #38).
229. **First published screen becomes home automatically** (2026-12-20; owner): publishing the
     first live screen of an app without a configured `home_screen` now sets `HOME_SCREEN` to that
     screen in `AdminScreens.publish` (and `AdminPublishing` updates `LiveScreens`), so new apps
     whose first screen is not named `main` serve `/brand` and open without 404s.
230. **Preview controls notification sorts to the top of the shade** (2026-12-20; owner): the
     sticky foreground notification was buried among low-priority notifications (`IMPORTANCE_LOW`
     channel). Its channel is now `IMPORTANCE_HIGH` but silent (no vibration, no badge); a channel
     created before the change is deleted and replaced (`ensureChannel`), since importance is fixed
     at creation, and `show()` re-posts right after.
231. **Preview controls notification really on top, and back after a swipe** (2026-12-21; owner):
     230 did not take effect on phones that had the old channel: Android restores a deleted
     channel's settings when one with the same id is created again, so it stayed `IMPORTANCE_LOW`
     (shown as silent). The channel has a new id (`composecast_preview_controls_high`, explicitly
     no sound) and the old one is deleted. Android 14+ lets users swipe away ongoing notifications,
     so the delete intent (`PreviewControlsNotification.Reposter`) re-posts it while Preview is in
     the foreground.
232. **Children of a `box` wrap their width** (2026-12-21; owner): they filled it, so a box's
     `horizontalAlignment: center` could not move a text (logo labels like "iShares" sat at the
     left), and a wrap-width box in a row (a chip) grew to the row's end around its filling text,
     squeezing a `weight` sibling to nothing. `box`/`fitBox` children now wrap like in Compose
     (`Slot.wrapWidth`); the renderer's own wrappers (gradient, button group) still fill. All demo
     and template screenshots are unchanged; `BoxChildWidthTest` covers both cases.
233. **T-096 `donut` component** (2026-12-21; owner): a ring of colored arcs sized by their share of
     `total` (or of their sum), with the total and a caption in the middle and optional thin frame
     rings. Segments bound to screen values follow sliders on the device, so an allocation chart
     (XTB "Edytuj plan") moves with its sliders instead of being a static drawing.
234. **T-097 Live links and `/updates`** (2026-12-21; owner, [ADR 0065](decisions/0065-live-links-and-updates.md)):
     an address like `/live` shows an app that a server admin (Apps page or MCP `set_app_alias`) can switch
     at any time; open apps follow through a WebSocket. The same channel tells them about publishes, so an
     open screen is replaced in place, without a spinner (`ComposeCastNavigator.refresh`). Schema v11.
235. **T-098 `/play`** (2026-12-21; owner, [ADR 0066](decisions/0066-public-play-page.md)): every app also
     runs in a browser, without the panel. rc-players 4.16.0 → 4.19.0: 4.16.0 refused every document with a
     text field ("Unsupported operation … opcode=60"), also in the editor's interactive preview. 4.19.0 draws
     the field but does not edit it, so the page and the iOS sample ask for the text when it is used.
236. **T-099 App events to a webhook** (2026-12-21; owner, [ADR 0067](decisions/0067-app-events-to-a-webhook.md)):
     `event` actions of `app-shell` apps were dropped; they now go to `POST /events` and on to the app's
     webhook, which may answer with the next action. First user: a live survey during a presentation.
     The iOS sample supports all three, uses the player's `compatible` mode (strict refuses a text field with
     a hint) and can hide its preview controls.
237. **T-100 A password for `/play`** (2026-12-22; owner, [ADR 0068](decisions/0068-play-password.md)): one
     optional password per server, set in "Live links" on the Apps page. It locks the page in the browser, not
     the app's public endpoints. A framing page on another site gets no cookie, so it passes `#password=…`.
238. **T-101 One password for the whole server** (2026-12-22; owner, [ADR 0069](decisions/0069-server-password.md)):
     the password now locks screens, data, events and the app list too. The Preview app asks for it when it
     connects, or gets it from a `/connect#password=…` QR code. Older Preview apps cannot open a locked server.
239. **Texts of a content-wide `column` in a row wrap** (2026-12-22; owner): they were told to fill a column that
     is as wide as its content. AndroidX still left room for a `weight` sibling, but rc-players (`/play`, iOS)
     gave the column the whole row, so the sibling (InPost "NADAWCA") got one letter per line. All demo and
     template screenshots are unchanged; `BoxChildWidthTest` covers it.
240. **T-065 started: the Address-book app** (2026-12-22; owner): SDK 0.23.0, the server's release; the
     R8 release works on the emulator. First content 1.33 s (median of 5 cold starts), the SDK adds
     about 0.9 MB to the APK, the list document is 136 KB and goes uncompressed. Gaps: T-102, T-103,
     T-104. Open: signing, distribution, a real device.
241. **rc-players 4.19.0 → 4.21.0** (2026-12-22; owner): the admin's interactive preview, `/play` and the iOS
     sample. No code change; checked as described in [remote-compose.md](remote-compose.md#community-players).
242. **Text inputs work in the iOS sample; rc-players 4.21.0 → 4.21.1** (2026-12-23; owner): the editor we wrote for
     the Compose player was merged upstream ([#1337](https://github.com/yschimke/rc-players/pull/1337)). Typed text
     replaces `{{inputs.x}}` in navigation, events and links, as on Android, instead of an alert asking for it. A new
     version of a screen waits until the user has stopped typing or touching it. Fixed on the way: a version that came
     under the finger lost the tap, and spaces in an event's arguments arrived as `+` from iOS. `/play` still asks for
     the text in a dialog and the admin preview only draws the fields.
243. **T-105 3D models: `model3d`** (2026-12-23; owner, [ADR 0070](decisions/0070-3d-models-from-glb-files.md)): a
     `.glb` file becomes a Remote Compose 3D scene on the server; a sideways drag, a slider or a value turns it. Up to
     20,000 triangles draw in about 11 ms a frame on the emulator, more than 50,000 are refused. Works in `/play` and
     the panel's interactive preview, not in the iOS sample. MCP `add_media` stores `.glb` files. Corrected on the way:
     3D came with alpha25 (alpha24 has only its opcode numbers), and MCP requests were cut at 4 MB, so `add_media` took
     files of 3 MB instead of 5. Found: the player slows every endless animation down to about 8 frames a second after
     3 seconds ([remote-compose.md](remote-compose.md) #41).
244. **T-102 Screen documents compressed with gzip** (2026-12-24): a client that accepts gzip gets documents and JSON
     compressed; the demo's contact list is 27,786 bytes instead of 132,776. The `ETag` is the same either way and an
     unchanged screen still answers `304`. The SDK needed no change: OkHttp asks for gzip and decodes it. `/admin` pages
     and live WebSocket frames stay uncompressed.
245. **T-104 `GET /version` answers the real release** (2026-12-24): the release workflow bakes the tag into the image;
     the main branch's image answers `main`, a local build `development`. Before, every server said `1.0.0`. The SDK
     guide and the app template say to read it there.
246. **T-081 Numbers in `value` fields** (2026-12-25): `gauge`, `progress`, `rating`, `kpi` and `donut` segments take
     `"value": 82` as well as `"82"` and `"{{metrics.cpu}}"`, with the serializer `model3d.rotation` already used; saved
     screens keep the string. `true` and `false` are refused there.
247. **T-081 Brand colors in custom `args`** (2026-12-25; owner): `"accent": "{{brand.primaryColor}}"` works for `color`
     params and follows light/dark mode, like the same token in a component's body. Before, the check refused it, also
     when the visual editor's own color picker had inserted it.
248. **T-106 `carousel`** (2026-12-25; owner, first pick from T-022, [ADR 0071](decisions/0071-carousel-that-rests-on-pages.md)):
     pages swiped sideways that always stop on a page, with dots or a bar. One swipe moves one page, however fast. The
     screenshot showed what the swipe tests had missed: page content measured too wide and an empty space below the
     cards; and `/play` refused the first version of the document. Tested with the real player under Robolectric, not
     yet on a device. Two sideways scrolls on one screen no longer move together there
     ([remote-compose.md](remote-compose.md) #23, #42).
249. **T-107 `modifier.tilt`** (2026-12-25; owner: "the remaining advanced features",
     [ADR 0072](decisions/0072-tilt-follows-the-phone.md)): components that follow the tilt of the phone. The player reads the
     sensor 5 times a second and does not redraw, so `sdk-android` now does both. Found on the way: an effect like
     `alpha` inside another one replaced the whole screen with the player's error (now refused), and a gradient did not
     fade or turn with its component (fixed). Tested with a simulated sensor, not yet on a device
     ([remote-compose.md](remote-compose.md) #43).
250. **T-108 `modifier.sound` and `modifier.particles`** (2026-12-25; owner: "the remaining advanced features",
     [ADR 0073](decisions/0073-sounds-and-particles-answer-a-gesture.md)): a short sound or confetti after a tap, played by the
     document alone. Neither is an action in Remote Compose, so the tap writes the time and an impulse on a canvas over the
     screen starts then. A player at rest has a clock that stands still, so touching the component first makes it draw
     ([remote-compose.md](remote-compose.md) #44). Not yet tried on a device.
251. **T-109 `include`** (2026-12-25; owner: "the remaining advanced features",
     [ADR 0074](decisions/0074-include-a-screen-in-other-screens.md)): the components of one screen inside others, with params
     and data of its own. Put together on the server, so apps need no update. A wrong include (unknown screen, circle, missing
     param) stops a publish, and an included screen cannot be removed.
252. **T-103 Plural forms** (2026-12-25; owner, [ADR 0075](decisions/0075-plural-forms-picked-on-the-device.md)): a screen declares
     the forms of a word in `plurals` and `{{x | plural:kontakty}}` gives the one for the number, in over 50 languages, for
     server values and for values on the phone, where the player picks it without a request. The address book no longer shows
     "1 contacts". Tested with the real player under Robolectric, not yet on a device.
253. **The showcase comes first** (2026-12-26; owner, [ADR 0076](decisions/0076-showcase-of-remote-compose-first.md)): a review
     found that the work since 2026-12-06 had served demos more than the first integration. New success criteria and a "Now"
     section in the roadmap: T-110 gallery on a phone and in `/play`, T-111 public address, T-112 script for a talk.
     T-065 and the 30-minute install wait. The roadmap, the queue and `AGENTS.md` name one order again.
254. **T-110 The gallery in both players** (2026-12-26; owner): every screen linked from `main` was opened, tapped and dragged
     in `/play`, and the capability matrix says how each group behaves there. Screens that work only on a phone say so. Found
     on the way: `/play` sent `+` for every space in a parameter and showed nothing for a `custom` action (both fixed), and
     several demo buttons did nothing in either player. Open: the owner's check on a phone (list in the task).
255. **Line widths in dp** (2026-12-27; owner, after the T-110 check): `gauge`, `sparkline` and the line of the area chart
     were drawn in screen pixels, so on a phone they were less than half as thick as on an ordinary monitor. Now they are
     dp, like every other size. Screens that use them look bolder without any change on their side.
256. **Review hardening** (2026-12-29): bounded `Includes` (`MAX_INCLUDE_DEPTH = 8`, `MAX_INCLUDE_EXPANSIONS = 128`,
     `MAX_EXPANDED_NODES = 2000`, memoized `withIncluded`/`isStatic`), lazy cached `BoundScreen.requiredRcVersion` (skipping
     `outline` when `playerVersion` is absent), bounded concurrency in `DataFetcher` (separate fetch/include pools with
     caller-runs fallback so nested includes never deadlock), `AdminScreens.preview` resolves `draft.id` to the draft so
     self-includes and cycles fail in preview as on publish, `FreshClockPlayer` re-syncs `MotionNames.MOTION` on visibility
     return, `TiltSensor.update(false)` clears `hasValue` to avoid stale orientation flash on resume, `play.js` guards
     query params without `=`, multi-gesture components emit `reactions.prepare` once, and `verify-sdk-consumer.sh` drops
     `-q` and passes `--stacktrace --no-daemon` for temporary consumer builds.
257. **rc-players 4.21.1 → 5.1.0 in `/play` and the panel's interactive preview** (2027-01-02; owner): every demo screen looks
     and answers taps as before; the breaking changes of 5.0.0 concern creating documents, not playing them
     ([remote-compose.md](remote-compose.md#community-players)). The iOS sample stays on 4.21.1 until someone checks it on a Mac.
