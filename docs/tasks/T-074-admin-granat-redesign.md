# T-074 — Admin visual language „granat + piasek" (owner-driven redesign)

- Status: ready (owner request 2026-12-08; supersedes the automatic queue while active)
- Module: server-admin
- Decision: [ADR 0043](../decisions/0043-admin-granat-visual-language.md)

## Goal

Restyle `/admin` to the shared „granat + piasek / ink & signal" language (same as BackupDashboard):
warm sand / night navy, granat accent, hairline borders, radii ≤ 6 px, mono for data/headings/
badges/labels, sans for prose, semantic status colours, inline-SVG theme toggle. **IA, class names,
`admin:…` IDs, HTMX hooks and behaviour unchanged.**

## Done (phase 2a, this increment)

- `_layout.ftl`: granat tokens (light/dark/media), mono/sans split, h1/h2 mono, hairline + small
  radii on card/rail/status/button/input/action-card/item-row/btn-link/live-badge/debug-badge/
  screen-pill/screen-card; semantic `--ok`/`--warn`; labels mono-micro; SVG theme toggle.
- `screens.ftl`: auto-refresh badge shows its interval (`… ms`), not a second „live"; draft meta
  reads „Draft pending · live published …".
- `AdminReadmeScreenshots`: NETWORKIDLE budget 180 s (emulated renderer can exceed 30 s).
- Verified: `:server-admin:test` + `:server-admin:playwrightTest` green; `screens.png` +
  `visual-editor.png` re-recorded and looked at.

## Next (phase 2b)

1. Re-record `data-binding.png` + `component-designer.png` (the emulated preview-renderer hangs on
   the `data` screen's `phone.png` — external data fetch under linux/amd64 emulation; retry when
   warm, or render that shot with a cached/static document). Look at the PNGs.
2. Sweep remaining pages (settings, users, templates, components, designer, revision, login) for
   leftover old-chrome rules (large radii / soft shadows on popovers, textareas, groups) and align
   to the tokens; keep Playwright green after each.
3. Optional owner decision: compact the two action-cards (reviewers call them redundant with the
   rail) — IA change, needs owner sign-off, not silent.

## How to verify

`./gradlew :server-admin:test :server-admin:playwrightTest`; `./scripts/admin-screenshots.sh`
(look at PNGs); `grep -- "--accent:" …/_layout.ftl` = `#23405e` / `#7ba3cc`.
