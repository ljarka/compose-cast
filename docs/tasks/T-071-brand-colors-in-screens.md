# T-071 — Brand color tokens (`{{brand.<field>}}`) in screen components & color picker

Status: done (2026-12-07) · Roadmap: C3 follow-up (owner 2026-12-07) · Depends on: T-040, T-049, T-057 · Module: protocol, sdk-server, server-admin

## Goal
Allow screen components and modifiers (`Text.color`, `Divider.color`, `Modifier.background`, `Border.color`, `Gauge.color`/`trackColor`, `Sparkline.color`, `Kpi.color`, `Slider.color`/`trackColor`) to reference `{{brand.<field>}}` tokens (just like custom components and the component designer), render them as Remote Compose themed colors (automatic Light/Dark switching), and offer them in the **Brand** section of the visual editor's color picker.

## Why
Today `{{brand.<field>}}` works in the component designer's color picker (auto-adapting to Light/Dark mode and Settings → Brand updates), while screen components only accept hardcoded hex colors. Allowing `{{brand.<field>}}` on screens unifies the two editors and makes themed screens effortless to build without hardcoding colors.

## Design
1. **`:protocol` (`ScreenValidation.kt`):**
   - Add `screenColorProblem(color: String)` accepting `#RRGGBB`, `#AARRGGBB`, or `{{brand.<field>}}` for `ComponentDefinition.BRAND_FIELDS` (`primaryColor`, `secondaryColor`, `backgroundColor`, `surfaceColor`, `textColor`, `outlineColor`).
   - Add `BrandColors.tokenField(value: String): String?` helper in `:protocol` so both `:protocol` and `:sdk-server` share one exact parser for `{{brand.<field>}}`.
   - Keep `BrandConfig.problems()` hex-only (`colorProblem`).
2. **`:sdk-server` (`RemoteComposeRenderer.kt`, `Modifiers.kt`, `Nodes.kt`, `Dashboard.kt`, `ScreenValues.kt`):**
   - Add `secondary` themed color to `ThemedPalette` (already computed in `RemoteComposeRenderer` as `lightSecondary`/`darkSecondary`, just expose it on `ThemedPalette`!).
   - Add `RenderEnv.resolveColor(value: String): RcColor` (or `ThemedPalette.brandColor(field: String): RcColor?`): if `value` is `{{brand.<field>}}`, return the corresponding RC themed `RcColor` from `env.theme` (automatic Light/Dark); otherwise `parseColor(value).rcColor()`.
   - Also support `resolveColor` for canvas/modifier usages (`Modifiers.kt`, `Nodes.kt`, `Dashboard.kt`, `ScreenValues.kt`).
3. **`:server-admin` (`VisualPages.kt`, `visual.ftl`, `_layout.ftl`, `ScreenAi.kt`):**
   - Pass the live brand's light & dark colors (using the same `BrandConfig` + defaults as `designer.ftl`) into `visual.ftl` (e.g. `<script type="application/json" id="brand-colors">`).
   - Enhance `enhanceColorInputs` in `_layout.ftl` so when `#brand-colors` is present, every `input[data-color-picker='true']` gets a **Brand** token group (`{{brand.primaryColor}}` … `{{brand.outlineColor}}`, with swatches matching the current preview Light/Dark theme) and displays the resolved brand swatch in the picker chip.
   - Update `ScreenAi.kt` prompt rule (screen colors now allow `{{brand.<field>}}` as well as hex).

## Acceptance criteria
- `:protocol` tests verify valid `{{brand.<field>}}` tokens pass on screen color fields, unknown `{{brand.nope}}` is rejected with a clear message, and `BrandConfig` itself still rejects `{{brand.x}}`.
- `:sdk-server` tests verify `{{brand.primaryColor}}` (and `secondaryColor`, `surfaceColor`, etc.) render on `Text`, `Modifier.background`, `Border`, `Divider`, `Gauge`, `Sparkline`, `Kpi`, `Slider` as RC themed colors (different in Light vs Dark).
- `:server-admin` unit + Playwright E2E test opens the color picker on a screen component in `visual.ftl`, picks a Brand token (`{{brand.primaryColor}}`), and verifies the input receives `{{brand.primaryColor}}` and autosaves cleanly.
- `./scripts/verify.sh` and `./gradlew :server-admin:playwrightTest` are green.

## Docs to update
`docs/screen-json-format.md`, `docs/admin-editor.md`, `server-admin/AGENTS.md`, `docs/history.md`, `docs/tasks/README.md`, `docs/STATUS.md`.
