# T-066 — Remote Compose showcase: gallery + capability matrix

Status: done (`d0f4486`) · Roadmap: S1 (success criterion 3) · Depends on: — · Module: server-app (demo), examples/demo, compat-tests, docs

## Goal

Make the demo app a gallery of what Remote Compose can do when documents come from a server, and
make coverage visible: one place says, for each RC capability group, where it is demonstrated or why
it is not ([ADR 0040](../decisions/0040-developers-first-and-remote-compose-showcase.md)).

## Why

The showcase is now one of the project's purposes. Today the demo screens (`main`, `layouts`,
`components`, `collections`, `adaptive`, `interactive`, `dashboard`, `custom`, `data`, `actions`,
`onboarding`, live) cover many RC groups, but nothing maps them to the RC catalog, and the home screen
is a mix of features rather than a tour.

## Design

- **Capability matrix:** add a column "Demonstrated" to `docs/remote-compose.md` → Procedural catalog
  (one row per RC group: Containers, Flow, Adaptive, State, Text, Image, Size/layout modifiers,
  Decoration, Scroll, Input, Actions in a click, Effects, Accessibility, Theming, Canvas, Dynamic
  values, Native views, Exotic). **Include the alpha24/25 gap-audit groups** (text input, nested
  documents, property bundles, data maps/functions, events, clip-path, 3D, paths, particles/sound,
  CustomComponent, header tags — 2026-12-07 audit). Each cell: demo screen id + golden PNG, or the
  task that will add it (T-017…T-022, T-018), or "not applicable: <reason>".
  `scripts/check-docs.sh` fails on an empty cell.
- **README:** a short "Remote Compose coverage" table generated from (or copied from) the matrix,
  with ✅ / ⏳ (task) per group, under Screenshots.
- **Gallery on the device:** the demo `main` screen gets a "Remote Compose showcase" section that
  links one screen per group already covered; each showcase screen starts with one sentence saying
  which RC primitives it uses. Both demo sources stay in sync: Kotlin `demo/` and `examples/demo/screens/*.json`
  (existing rule: both paths render byte-identical documents).
- Reuse existing screens; add a new one only for a covered group without its own screen.

## Steps (files to touch)

1. `docs/remote-compose.md` (matrix) + `scripts/check-docs.sh` (no empty cell).
2. `server-app/.../demo/DemoMainScreen.kt`, `examples/demo/screens/main.json` (+ new screens if needed).
3. `compat-tests` goldens for new/changed screens — look at the PNGs before recording (rule 4).
4. README section; `docs/feature-checklist.md`.

## Acceptance criteria

- Every catalog group has a filled "Demonstrated" cell; check-docs enforces it.
- On the emulator the showcase section reaches every covered screen (Maestro flow in
  `app-template/maestro/` extended).
- Goldens recorded and looked at; README table matches the matrix.

## Verification

`./scripts/verify.sh`; emulator + Maestro ([playbook](../playbooks/verify-on-emulator.md)).

## Out of scope

New RC features — they come with S2–S7 (T-018, T-017, T-020, T-019, T-021, T-022).

## Result (2026-12-07)

- Capability matrix: `Demonstrated` column on the Procedural catalog (demo + golden / task /
  reason), including the alpha24/25 gap-audit groups; `check-docs.sh` fails on empty cells.
- README "Remote Compose coverage" table; every demo screen opens with a one-sentence
  RC-primitives caption; `main` has the "Remote Compose showcase" section (8 links).
- `parcel-tile`/`promo-card` gained semantics descriptions; tap tests use
  `ScreenDocument.layoutNodes()` (layout-shift-proof); goldens re-recorded and looked at.
- `app-template/maestro/showcase.yaml` verified on the emulator: all 8 showcase screens reached,
  captions asserted, back navigation works. Maestro matches full regexes — caption assertions
  use `.*….*`.
