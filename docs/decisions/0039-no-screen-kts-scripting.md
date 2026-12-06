# 0039 — No `.screen.kts` scripting: the `server-scripting` module is removed

- Status: Accepted (owner, 2026-12-06)
- Date: 2026-12-06
- Related: [0010](0010-executable-rules-verify-tasks.md) (architecture rule R8 retired), [0015](0015-screen-model-is-the-product.md), [0023](0023-module-structure.md)

## Context

`server-scripting` was created early as a placeholder for hot-reloaded `.screen.kts` Kotlin scripts
(feature checklist, "Later / chores"). It never got any code: only a `build.gradle.kts`, an
`AGENTS.md`, a dependency from `server-app`, a `COPY` in the server Dockerfile, a build step in
`verify.sh` and architecture rule R8 (no Ktor in it).

Meanwhile every use case it was meant for is covered differently: JSON screen files reload without a
restart (T-042), and the admin panel (visual editor, drafts, live phone preview) is the main way to
build screens. Kotlin scripts would be a third authoring path for developers only, against the
mission (a non-developer ships an app), and would add the Kotlin scripting compiler to the server image.

## Decision

Remove the module and everything that only existed for it; `.screen.kts` hot reload is dropped.
Screens are authored as JSON files, in the Kotlin DSL (compiled with the server), or in the admin
panel — all producing the same `ScreenDefinition` (ADR 0015).

## Consequences

- One module, one Docker layer and one Gradle build step fewer; R8 in `check-architecture.sh` is
  retired (the number is not reused).
- Bringing scripting back means a new ADR and a new module created from scratch.

## How to verify it still holds

`grep -n server-scripting settings.gradle.kts` finds nothing.
