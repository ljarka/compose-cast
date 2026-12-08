# T-074 — Admin visual language „granat + piasek" (owner-driven redesign)

- Status: done (owner closed it 2026-12-08; the `data-binding.png` re-record moved to [T-075](T-075-admin-screenshots-host-renderer.md))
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

1. ~~Re-record `data-binding.png`~~ **moved to [T-075](T-075-admin-screenshots-host-renderer.md)**
   (owner 2026-12-08; a native arm64 image is impossible upstream, T-075 uses the renderer on the
   host instead). Was blocked (environmental): the linux/amd64 preview-renderer under
   Apple-silicon emulation hangs on the `data` screen's `phone.png` (external API fetch; egress
   verified OK). `screens.png`, `visual-editor.png`, `component-designer.png` are current (helper now
   captures static documents before `data`). Fix properly by building a native arm64 renderer image
   (separate task) or warming/caching, then re-record and look at the PNG.
2. ~~Sweep remaining pages for leftover old-chrome rules~~ **done** (26 rules: popovers, textareas,
   selects, groups, pickers, thumbs, item-badge, ai-*, tree, ok/warning vars, brand/th/fields-title
   mono). Playwright green after.
3. ~~Compact the two action-cards~~ **done** (owner approval 2026-12-08, ADR 0044): slim `.create-bar`
   of `.bar-link` links; dead `.action-*` CSS removed; Playwright assertion updated; README admin
   section describes the granat language + create bar.

## How to verify

`./gradlew :server-admin:test :server-admin:playwrightTest`; `./scripts/admin-screenshots.sh`
(look at PNGs); `grep -- "--accent:" …/_layout.ftl` = `#23405e` / `#7ba3cc`.
