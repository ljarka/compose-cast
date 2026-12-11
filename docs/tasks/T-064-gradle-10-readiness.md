# T-064 — Gradle 10 readiness: detekt 2.x and no deprecated Kotlin DSL

Status: blocked: detekt 2.x stable for Kotlin 2.4 (checked 2026-12-11) · Roadmap: quality · Depends on: — · Module: root build, preview-renderer

## Goal

`./gradlew help --warning-mode all` prints no Gradle deprecation warnings, so the build keeps working
when Gradle 10 removes the deprecated APIs.

## Why

`./gradlew help --warning-mode all --stacktrace` on Gradle 9.6.0 (2026-12-06) reports three warnings,
all "scheduled to be removed in Gradle 10":

1. `ReportingExtension.file(String)` — from **detekt 1.23.8** itself (`DetektPlugin.apply`, applied in
   the root `build.gradle.kts:63-64`). Not fixable in our code; needs detekt 2.x.
2. `val name by creating { }` — **our code**: `preview-renderer/build.gradle.kts:37`
   (`val androidAll: Configuration by configurations.creating`).
3. `val name by registering { }` — **our code**: `preview-renderer/build.gradle.kts:58`
   (`val installRenderer by tasks.registering`).

## Design

- (2) and (3): `val androidAll = configurations.create("androidAll") { … }`,
  `val installRenderer = tasks.register("installRenderer") { … }`. Trivial; do these first, commit separately.
- (1): upgrade to the current **stable** detekt 2.x. Before writing code, read its release notes and
  migration guide (do not guess): the plugin id, the Gradle extension/task packages, renamed config
  keys and rules, and Kotlin 2.4 compatibility. Things known to differ in 2.x (verify): plugin id
  `dev.detekt` instead of `io.gitlab.arturbosch.detekt`, new package names for `DetektExtension`
  and `Detekt`, some rules renamed or moved between rule sets.
  - Update `gradle/libs.versions.toml` (version + plugin id), the `subprojects { … }` block in the root
    `build.gradle.kts`, and `config/detekt/detekt.yml` (renamed rules/keys; detekt fails on
    unknown config keys, which shows what to rename).
  - Keep every threshold and every exclusion with its comment as is; if a rule was renamed, keep the
    comment and the reason. New findings from changed rules: fix them, or raise a threshold with a
    reason in the yml (its header rule).
  - If no stable detekt 2.x supports our Kotlin version yet: do only (2)+(3), set this task to
    `blocked: detekt 2.x stable for Kotlin 2.4` and record the check date in this file.

## Steps (files to touch)

1. `preview-renderer/build.gradle.kts` → `./scripts/verify.sh --renderer`.
2. `gradle/libs.versions.toml`, root `build.gradle.kts`, `config/detekt/detekt.yml`.
3. `./gradlew help --warning-mode all` — no deprecation lines.

## Acceptance criteria

- `./gradlew help --warning-mode all 2>&1 | grep -i "deprecated"` prints nothing.
- `./gradlew detekt` is green with the same set of thresholds/exclusions (or each change explained in
  `detekt.yml`); `verify.sh` still fails on a violation (introduce one locally to check, then remove it).

## Verification

`./scripts/verify.sh`, `./scripts/verify.sh --renderer`.

## Docs to update

`AGENTS.md` → Environment (toolchain line, if detekt is named), `preview-renderer/AGENTS.md` if it
documents the build, the T-055 note in `config/detekt/detekt.yml` header, `docs/history.md`.

## Out of scope

Gradle configuration cache (separate item in the feature checklist), upgrading Gradle itself.

## Result so far (2026-12-11)

- (2) and (3) done in `2e07fcc`: `configurations.create("androidAll")` and
  `tasks.register("installRenderer")`. `installRenderer` and `RendererTest` are green.
  `./gradlew help --warning-mode all` now prints only the detekt warning (1).
- (1) **blocked:** checked on 2026-12-11. The Gradle Plugin Portal (`dev.detekt`) and Maven Central
  (`dev.detekt:detekt-cli`) have only `2.0.0-alpha.0` … `2.0.0-alpha.8`, and the latest stable
  GitHub release is still `v1.23.8` (2025-02-21). `2.0.0-alpha.8` (2026-12-11) is built against
  Kotlin 2.5.0, Gradle 9.9.4 and AGP 9.5.3 (release notes); we're on Kotlin 2.4.21. No alpha in
  the build.
- **Unblock when:** a stable `dev.detekt` 2.x is released that supports our Kotlin version (or we
  move to that Kotlin). Then do step 2 of the Design as written. Check with
  `gh api repos/detekt/detekt/releases/latest --jq .tag_name`.
