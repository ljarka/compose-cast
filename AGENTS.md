# compose-cast — AGENTS.md

Self-hosted server-driven UI for **Android developers**: screens are defined on the server (Kotlin
DSL, JSON, admin panel as the team's CMS), data comes from HTTP APIs bound on the server, and apps play
the result natively through `sdk-android`. Also a **showcase of Remote Compose**
([ADR 0040](docs/decisions/0040-developers-first-and-remote-compose-showcase.md)). **Android only**
([ADR 0022](docs/decisions/0022-android-only.md)): **Remote Compose** documents played by the RC player. Mission, tech stack, roadmap: [specs/](specs/mission.md).

This file is the index. Keep it short (< 150 lines); details live where the table below says.

## Start here (first time in this repo)

1. Read this file, then [docs/tasks/README.md](docs/tasks/README.md).
2. Run `./scripts/verify.sh` (it finds the JDK and Android SDK itself; `--quick` skips Android and
   screenshots — enough only for server-only work). It must be green before you change anything;
   if not, fixing it is your first task.
3. The owner's request wins. Without one, take the **first `ready` task** in the queue and follow its
   file; use the [playbooks](docs/playbooks/README.md) for recurring procedures.
4. Before touching an area, read its module `AGENTS.md` and the ADRs it links.
5. Finish with the Definition of Done below; leave the next task specified for the next agent.

## Where knowledge lives

| Need | Read |
|---|---|
| **What to do next, exactly** | [docs/tasks/](docs/tasks/README.md) (task queue) |
| One-page overview (generated, never edit) | [docs/STATUS.md](docs/STATUS.md) — `./scripts/gen-status.sh` |
| How to do recurring things (add component, upgrades, emulator) | [docs/playbooks/](docs/playbooks/README.md) |
| **Mission, principles, non-goals · tech stack · roadmap (the plan)** | [specs/mission.md](specs/mission.md) · [specs/tech-stack.md](specs/tech-stack.md) · [specs/roadmap.md](specs/roadmap.md) — read before any feature; change them together |
| What already works (feature inventory, ideas backlog) | [docs/feature-checklist.md](docs/feature-checklist.md) |
| Why something is the way it is | [docs/decisions/](docs/decisions/README.md) (ADRs) |
| Screen JSON format (every component, modifier, binding) | [docs/screen-json-format.md](docs/screen-json-format.md) |
| Admin visual editor, palette, data source wizard, field picker (how + why) | [docs/admin-editor.md](docs/admin-editor.md) |
| **Android SDK integration guide** (3 levels, headers/auth, live, dark mode, errors, R8) | [docs/guides/android-sdk.md](docs/guides/android-sdk.md) |
| Let an AI agent edit screens over MCP (agent tokens, tools) | [docs/guides/mcp-agents.md](docs/guides/mcp-agents.md) |
| Admin UI reference IDs (`admin:…` debug mode map) | [docs/admin-ui-map.md](docs/admin-ui-map.md) |
| How Remote Compose actually behaves (per version) | [docs/remote-compose.md](docs/remote-compose.md) |
| A2UI facts for the authoring chat (T-079, per version) | [docs/a2ui.md](docs/a2ui.md) |
| New RC release? (watch it: alpha, semantics change) | `./scripts/check-rc-release.sh`, [release notes](https://developer.android.com/jetpack/androidx/releases/compose-remote), [upgrade playbook](docs/playbooks/upgrade-remote-compose.md) |
| What was done when | [docs/history.md](docs/history.md) |
| A module's scope, files, decisions | `<module>/AGENTS.md` |

Do not load the whole project: root `AGENTS.md` → task → the modules in its `Module:` line
([ADR 0023](docs/decisions/0023-module-structure.md)).

## Module map

| Module | Scope | Status |
|---|---|---|
| `protocol` | Screen model `ScreenDefinition` + `ScreenJson`, `Action` + codec, `Headers`, `BrandConfig` | done |
| `sdk-server` | DSL/JSON → `ScreenDefinition` → RC documents (`RemoteComposeRenderer`), `ScreenRegistry` | done |
| `server-app` | Ktor server; demo screens in `demo/` (`demoScreens()` in `Screens.kt`) | done |
| `sdk-android` | Fetch RC documents, play with `remote-player-view` (`ComposeCastScreen`) | done |
| `app-shell` | The Android app itself (activity, back stack, states, action routing), configured via resources | done |
| `app-template` | Demo app built like an app repository: `io.composecast.app` + `compose-cast.properties` | done |
| `app-preview` | The generic compose-cast Preview app (`app.preview=true`): any server via `/connect` link or typed (T-045) | in progress |
| `app-authoring` | The Preview app's AI authoring chat (T-079): sign in, chat, every version as RC, publish; the only A2UI user (ADR 0047/0048) | in progress |
| `gradle-plugins` (included build) | `io.composecast.app` Gradle plugin: properties → branded app + shell | done |
| `compat-tests` | Screenshot tests server → player; goldens = README images | done |
| `preview-renderer` | Optional service: RC document → PNG with the real player under Robolectric, the admin's phone frame (T-048, ADR 0032; linux/amd64) | done |
| `server-store` | Admin database (SQLite/Exposed): screens with drafts + history, users + sessions, app settings (T-007) | done |
| `app-templates` | Bundled app templates (News, Shop, Events, Weather, Blank) + the bundle format (ADR 0031, T-030) | done |
| `server-mcp` | MCP tools for agents (T-084, ADR 0060): `ComposeCastMcp` tools, stateless Streamable HTTP `mcpEndpoint`, `ScreenAuthoring` (implemented by `server-admin`, at `/admin/api/mcp`) | done |
| `server-admin` | Admin panel at `/admin` (Ktor + Freemarker): login + roles, screens (editor, drafts, publish, history, rollback), settings (T-007) | done (MVP) |
| planned: `server-ai`, `server-forms`, `server-auth`, `server-push`/`android-push`, `server-analytics`, `server-flags` | one feature = one module with its own `AGENTS.md` ([ADR 0023](docs/decisions/0023-module-structure.md)) | planned |

## Rules

1. **Remote Compose stays the Android wire format** — never add a custom Android renderer
   ([0001](docs/decisions/0001-remote-compose-wire-format.md)).
2. RC creation API only in `sdk-server/.../render/` (`RemoteComposeRenderer`); RC player API only in `sdk-android`; no RC
   types in public APIs ([0002](docs/decisions/0002-confine-restricted-remote-compose-api.md)).
3. **Never guess RC behavior** — read the sources jar ([how](docs/remote-compose.md#how-to-research-the-api-do-this-instead-of-guessing))
   and record what you verified in `docs/remote-compose.md` with the version.
4. Every visual change keeps screenshot tests green or re-records them after **looking at the PNGs**
   ([0006](docs/decisions/0006-screenshot-tests-as-goldens.md)). Every new component gets one.
5. Verify on a device/emulator for anything rendering-related; unit tests have missed every
   rendering bug so far.
6. Changing an accepted decision = new ADR that supersedes it. Architecture rules are enforced by
   `scripts/check-architecture.sh` ([0010](docs/decisions/0010-executable-rules-verify-tasks.md)).
7. Git: work on `main` (or the branch/worktree you were given). **Commit** finished, verified work
   (`verify.sh` green) without asking: small commits, conventional messages (`feat:`, `docs:`,
   `fix:`). **Push only when the owner asks** (owner, 2026-11-16).
8. **Never commit sensitive data:** no secrets, `.env`, keystores, real API keys, personal data, and
   no AI chat histories or tool state (`.claude/`, `.copilot/`, `copilot/`, `.obsidian/`, all
   gitignored). Before every commit, check `git status` and stage files by name, never `git add -A`
   or `git add .`.
9. **Verify `/admin` UI changes with Playwright** — run `./gradlew :server-admin:playwrightTest`
   and add/update browser E2E tests whenever touching templates, HTMX, `designer.js`,
   `component-ai.js`, or admin routes.

## Definition of Done (every task)

- [ ] `./scripts/verify.sh` green (same as CI: docs, architecture, formatting, builds, lint, screenshots).
- [ ] Admin UI touched → `./gradlew :server-admin:playwrightTest` green (and new/changed flows covered).
- [ ] Module `AGENTS.md` updated (files, decisions) for every module touched.
- [ ] New decision → ADR; new RC fact → `docs/remote-compose.md`; entry in `docs/history.md`.
- [ ] `docs/feature-checklist.md` boxes ticked; `specs/` updated if the step, a choice or a principle changed; README screenshots current.
- [ ] Task queue updated (then `./scripts/gen-status.sh`): task `done` (add the commit hash after committing), next
  task specified enough to start.

## Environment

- JDK 21 (Homebrew `openjdk@21`). `scripts/verify.sh` finds it; for raw `./gradlew` in agent
  shells (no `~/.zshrc`): `export JAVA_HOME=/opt/homebrew/opt/openjdk@21`.
- Android SDK `~/Library/Android/sdk` (`local.properties` is gitignored; `verify.sh` falls back to
  `~/Library/Android/sdk` or `~/Android/Sdk`); AVD `Medium_Phone_API_37.0`, start it with
  `-gpu host` (≈20x faster). On Linux `verify.sh` also probes `/usr/lib/jvm/*21*`.
- UI clicking on the emulator: **Maestro** (`/opt/homebrew/bin/maestro`, 2.12.1), flows in
  `app-template/maestro/` ([playbook](docs/playbooks/verify-on-emulator.md)).
- `gh` CLI (`/opt/homebrew/bin/gh`, logged in as the owner, scope `repo`): CI runs
  (`gh run list/watch`), releases. https://github.com/ljarka/compose-cast/actions
- Toolchain: AGP 9.5.1 (built-in Kotlin: never apply `org.jetbrains.kotlin.android`), Gradle 9.6.0,
  Kotlin 2.4.21, Compose BOM (`platform(libs.compose.bom)`), compileSdk 37 / targetSdk 36,
  Ktor 3.6.1, RC 1.0.0-alpha26. All versions in `gradle/libs.versions.toml`.
- Code intelligence: MCP `serena` (`.serena/project.yml`, `kotlin`) — prefer symbol lookup,
  references and symbol-level edits over grep/full-file reads.

## Commands

```bash
./scripts/verify.sh                               # = CI (.github/workflows/ci.yml)
./scripts/verify.sh --quick                       # docs + architecture + formatting + JVM build/tests
./scripts/verify.sh --docker                      # server image + distribution/ install smoke test (CI job `docker`)
./scripts/verify.sh --renderer                    # preview renderer image renders the demo main (CI job `preview-renderer`)
./gradlew spotlessApply                           # fix formatting (ktlint, rules in .editorconfig)
./gradlew detekt                                  # static analysis (rules: config/detekt/detekt.yml)
./gradlew :compat-tests:recordRoborazziDebug      # accept intended visual changes (look at PNGs!)
./gradlew :server-admin:playwrightTest            # admin UI browser E2E tests (run playwrightInstall once)
./scripts/admin-screenshots.sh                    # README screenshots of /admin (Docker: preview-renderer)
./scripts/verify-app-repository.sh [--install]    # publish dry run + build distribution/android-app-no-code (plugin, no Kotlin)

# Server + debugging (endpoints: server-app/AGENTS.md)
docker compose up -d                              # image from server-app/Dockerfile, examples/demo
./gradlew :server-app:run
curl localhost:8080/screens/main/debug            # decoded RC document tree

# Android end to end: docs/playbooks/verify-on-emulator.md
maestro test app-template/maestro/smoke.yaml      # click through the demo app (emulator + server running)
```

## Current focus

[Roadmap](specs/roadmap.md) → [task queue](docs/tasks/README.md). Developers first + RC showcase
(ADR 0040): **T-061 SDK guide** → **T-068 mixed apps** (native ↔ screen bridge) → **T-066 showcase gallery** → T-067 community players spike → quality
(T-064, T-063) → **T-079 phone authoring chat** → RC catalog (T-018, T-017, T-020, T-019, T-021) → **several apps per server**
(T-089 → T-093, [ADR 0062](docs/decisions/0062-several-apps-per-server.md)) → **T-065 Address-book** and its gaps (T-102…T-104) → T-022.
Waiting for the owner: T-065 (release key, distribution), T-045 B3 (fresh VPS). Android only ([ADR 0022](docs/decisions/0022-android-only.md)).
