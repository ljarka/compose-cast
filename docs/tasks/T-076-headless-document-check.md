# T-076 — Headless document check: lay out every rendered document with `remote-core` before it ships

Status: later · Roadmap: quality (idea from the Kobento review, 2026-12-11) · Depends on: — · Module: sdk-server (`render/`), server-admin, docs

## Goal

Every RC document the server produces gets a cheap check, with no device, Robolectric or Docker:
`remote-core` parses it, lays it out at phone size, and returns a list of problems. Failing checks
block a publish in `/admin` and fail the demo-screen tests.

## Why

- Rules 4 and 5 rely on screenshots and the emulator, and both are slow. Unit tests have missed every
  rendering bug so far. Some failures don't need pixels to catch: a component with size 0, a child
  laid out outside its parent, an op the declared profile doesn't allow, a `{{host.x}}` with no
  matching named variable.
- [Kobento](https://github.com/kobento) (see `docs/remote-compose.md` → Community players) shows
  this works: `kobento-tools/conformance/java-layout.sh` (`ae9d4b7`, 2026-12-05) runs androidx's
  `remote-core` on the JVM with `MockRemoteContext` and prints `LAYOUT id x y w h Type` for any
  document. Their MCP tools also "audit for what Android's player would reject" before a
  document is published.
- `sdk-server` already depends on `remote-core` and already parses its own output
  (`RemoteComposeRenderer`: `CoreDocument.initFromBuffer` for `/debug` and live updates), so the
  dependency is already in place.

## Design

1. **Spike first (rule 3, read the alpha25 sources in `~/androidx`, commit `4b0d353e601^`):**
   - `MockRemoteContext` lives in `remote-creation`'s **jvmTest** and is not published. Find out
     the smallest `RemoteContext` subclass we can own that runs measure + layout (text measurement
     can be fixed-size the way the mock does it: 100×10 for simple text, 30 per char × 40 for
     complex text, according to Kobento's notes; check this).
   - Which `CoreDocument` calls do the layout pass (`initializeContext`, `paint`/`measure` on the
     root layout component) and how bounds are read back.
   - Record the findings in `docs/remote-compose.md` with the version.
2. **Placement:** the RC types stay in `sdk-server/.../render/` (rule 2). The public API is
   `DocumentCheck.run(bytes): List<DocumentIssue>` (path-free, no RC types), where `DocumentIssue`
   = `severity`, `code`, `componentId`, `message`. If the spike needs anything outside
   `remote-core`'s public surface, stop and write an ADR (amends 0002).
3. **First checks** (start with few, each with a test):
   - parse errors or unknown opcodes (the bytes don't round-trip);
   - layout components with width or height 0 that have visible children (excluding intended
     `spacer` components);
   - children whose bounds fall entirely outside their non-scrolling parent;
   - named host variables declared in the screen model (`host` block, ADR 0042) but missing from
     the document's named variables, and the reverse.
   Text sizes come from the mock measurer, so no check may depend on text width.
4. **Where it runs:** `sdk-server` tests over every demo screen (both demo forms); the `/admin`
   publish action (issues shown in the existing error area, errors block publishing, warnings
   don't); optionally `GET /screens/{id}/check` next to `/debug` (JSON).

## Steps (files to touch)

1. Spike notes → `docs/remote-compose.md` (new behavior entry).
2. `sdk-server/.../render/DocumentCheck.kt` + tests (one per check, built from documents with a
   known defect).
3. Demo-screen test: every demo screen has 0 errors.
4. `server-admin` publish route + template (Playwright test: a screen with a known defect can't be
   published).
5. `server-app` `/screens/{id}/check` (optional) + `server-app/AGENTS.md` endpoint list.

## Acceptance criteria

- The check runs in < 50 ms for the largest demo screen (`collections`, ~19.5 KB) on the JVM.
- All demo screens pass, and a document deliberately broken in each listed way is caught.
- No RC type leaves `render/` (`scripts/check-architecture.sh` green).

## Verification

`./scripts/verify.sh`, `./gradlew :server-admin:playwrightTest`.

## Docs to update

`sdk-server/AGENTS.md`, `server-admin/AGENTS.md`, `docs/remote-compose.md`, `docs/history.md`,
`docs/feature-checklist.md`.

## Out of scope

Pixel comparison (still `compat-tests` + preview renderer); running androidx's
`compose/remote/layout-specs` corpus (a possible follow-up for the
[RC upgrade playbook](../playbooks/upgrade-remote-compose.md)); using Kobento's own tools at runtime.
