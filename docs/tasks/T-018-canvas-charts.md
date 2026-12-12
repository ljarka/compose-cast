# T-018 — Canvas: progress bar, bar/area charts, rating, gradient backgrounds

Status: in progress (narrowed 2026-12-12) · Roadmap: S3 · Depends on: T-012, T-047 · Module: protocol, sdk-server, server-admin, server-app, compat-tests

## Goal

The drawn components still missing from the screen model: a **progress bar**, **bar and area
charts** with labels, a **star rating**, and **gradient backgrounds** on any component.

## Narrowed scope (owner, 2026-12-12)

Written for alpha23 before T-047 and T-049/T-057. Already covered, so **not** in this task:

| Originally planned | Covered by |
|---|---|
| Progress ring | `gauge` (T-047) |
| Line chart | `sparkline` (T-047): a line without labels |
| Shapes, custom drawings, gradients inside a component | custom components in RC JSON / the designer (T-049, T-057; `fill2` + `gradientAngle`) |

Left for this task: progress bar, bar + area chart, rating, gradient as a modifier.

## What the RC API offers (alpha25, read in `~/androidx` at `4b0d353e601^`, 2026-12-12)

- `RcPaintScope.linearGradient(startX, startY, endX, endY: Float | RcFloat, colors: IntArray, positions, tileMode)`
  and `radialGradient(centerX, centerY, radius: Float | RcFloat, …)`. The DSL takes **literal ARGB
  only**. The core op has a per-color **id mask**, so stops can be themed color IDs: `PaintBundle` stores
  `(idMask << 16) | len`, `RcPaint.setLinearGradient(…, colors, mask, positions, tileMode)` exists,
  and the JSON parser sets the bit for `$colors.x`, as in behavior 16. The DSL methods pass mask `0`.
- **No gradient `background` modifier**: `Modifier.background` takes `Int`, `RcColorValue` or
  `RcColor` only. So a gradient background is a `Canvas(fillMaxSize)` that paints under the
  component's children (behavior 5: draw ops paint before the children).

## Design

All new components are drawn on a Canvas with coordinates from `componentWidth()`/`componentHeight()`
(they scale with the width). Colors default to the brand/theme colors as in `gauge`/`sparkline`.
Values are strings, so they accept `{{bindings}}`.

1. **`progress`** (bar):
   `{ "type": "progress", "value": "0.62", "min": 0, "max": 1, "color", "trackColor", "height": 8 }`.
   It has a rounded track and a rounded fill, full width by default. Live value and animation work
   like `gauge` (`resolveValueRef`, `anim()` only on float expressions, behavior 19). The ring stays
   `gauge`; the docs point to it.
2. **`chart`** (`kind`: `bar` | `area`):
   `{ "type": "chart", "kind": "bar", "values": "{{w.hourly}}", "labels": ["0h","6h","12h","18h"], "min", "max", "color", "height": 160 }`.
   `values` parses like `sparkline` (`NumberList`, ≥ 2 numbers, normalized on the server). Live
   updates replace the array by id, and the number of bars is fixed by the first render, as for
   `sparkline`. `area` is a filled path under the line, with the line on top. `labels` is optional:
   a row of muted texts under the canvas, spread evenly, at most 6 shown. With 24 values and
   24 labels, every 4th is shown. `line` is **not** a kind: use `sparkline`.
3. **`rating`**:
   `{ "type": "rating", "value": "4.5", "max": 5, "size": 20, "color", "trackColor" }`.
   Stars are a canvas path (5-point polygon). Half stars use a clip rect over the filled star.
   The value comes from a binding at render time. Live updates aren't needed.
4. **`gradient` modifier** (box model, ADR 0020): `"gradient": { "colors": ["#FF3B5BDB", "primary"], "angle": 90, "kind": "linear" }`
   (`radial`: center out to the farthest corner). 2–4 colors. Brand color names allowed. It paints
   under `background` + the children, inside the component's `clip`/rounded shape. It's a separate
   field (not a `background` object) so stored screens and the admin's color field stay as they
   are. **Theming:** first check whether render code can reach `RcPaint` with a mask, so brand
   names switch with light/dark. If not, resolve them to their light value and record the gap in
   `docs/remote-compose.md`.

Validation in `ScreenValidation` with JSON paths: `min < max`, `max` 1..10 for `rating`, 2–4 gradient
colors, valid `kind`. Admin: palette entries + forms from the model descriptors (ADR 0028), and
AI-layout prompt components list (`ScreenAi.kt`).

## Steps (one commit each, verify.sh green each time)

1. `progress`: model + DSL + validation + renderer + test + demo + golden.
2. `chart` (bar, area, labels): the same.
3. `rating`: the same.
4. `gradient` modifier: spike on themed stops → model + renderer + golden (light and dark).
5. Demo screen `charts` (DSL + JSON copy in `examples/demo/screens/`, showcase gallery entry) at
   two widths (phone + tablet golden), emulator check (rule 5), admin palette + Playwright.

## Acceptance criteria

- Progress bar, bar and area chart with 24 values, rating with a half star, and a gradient card
  render and scale with width (two widths, goldens looked at).
- Brand/theme colors work in light and dark (gradients: themed or the documented fallback).
- `./scripts/verify.sh` and `./gradlew :server-admin:playwrightTest` green.

## Docs to update

`docs/screen-json-format.md`, `docs/remote-compose.md` (gradient mask, canvas behavior, version),
`protocol/AGENTS.md`, `sdk-server/AGENTS.md`, `server-admin/AGENTS.md`, `docs/feature-checklist.md`,
README screenshots if the gallery changes, `docs/history.md`.

## Out of scope

Line charts (`sparkline`), progress ring (`gauge`), axes/grid/tooltips, animated drawings driven
by time/touch (T-019/T-020), shapes as screen-model primitives (custom components cover them).
