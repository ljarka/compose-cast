# 0043 — Admin visual language: „granat + piasek" (ink & signal)

- Status: Accepted
- Date: 2026-12-08

## Context

The admin panel's inline CSS (ADR 0012) used the logo's teal as `--accent` (owner note 2026-12-06)
on a neutral zinc/slate ramp with 8–14 px radii and soft shadows — the recognisable "default
component-library" look. The owner asked for a redesign that does not read as generic
AI-generated UI, shared with the BackupDashboard monitor. A mockup of the Screens list in the new
language was blind-reviewed by two independent models (Claude Code, Antigravity/Gemini): both
confirmed the absence of the usual tells (no Inter-dominance, no purple/indigo, no gradients,
glassmorphism, soft shadows, pill badges or emoji icons) and flagged craft issues (duplicated
status badges, contradictory draft+published meta, emoji theme toggle, mobile top-bar wrap),
which were fixed in the mockup before implementation.

## Decision

Adopt one visual language across `/admin` (and BackupDashboard), expressed as CSS custom
properties in `_layout.ftl`:

- **Neutrals:** warm sand paper `#f2efe6` / surface `#fbf9f3` (light); night navy `#10151d` /
  surface `#171e28` (dark). Hairline 1 px borders `#ddd6c4` / `#2b3441`; radii ≤ 6 px; no soft
  shadows, no gradients, no glassmorphism.
- **Accent = granat** `#23405e` (light) / steel `#7ba3cc` (dark), with `--on-accent` chosen for
  contrast (never hard-code `#fff` on the accent). This **supersedes the teal-accent owner note**:
  the logo keeps its teal/slate brand mark, but UI accent is granat so it never collides with a
  status colour.
- **Status colours are semantic only:** live/published green, draft amber, unpublished muted,
  live-update pulse red. The auto-refresh badge shows its interval (e.g. „30 s"), not a second
  „live", so it is not confused with the published status.
- **Typography:** monospace (`--mono`) for headings, ids, labels, badges and tabular data;
  proportional sans (`--sans`) for prose. A draft on top of a published screen reads
  „Draft pending · live published …", never a bare contradictory „Published …".
- **IA unchanged:** top bar + icon/label rail (owner 2026-11-26), card grid, `admin:…` debug IDs,
  HTMX hooks and all class names stay. The create entry point is a compact bar (ADR 0044,
  superseding the action-cards-first note).

## Consequences

- New admin pages reuse the tokens and the mono/sans split; do not reintroduce teal as `--accent`,
  pill badges, large radii or decorative colour.
- Because class names/IDs/behaviour are untouched, Playwright E2E and the routing/role tests stay
  green; only pixels change, so README screenshots are re-recorded (look at the PNGs).
- The theme toggle uses an inline SVG (same icon language as the rail), not emoji.

## How to verify it still holds

- `./gradlew :server-admin:playwrightTest` green after any template change.
- `grep -n -- "--accent:" server-admin/src/main/resources/templates/admin/_layout.ftl` shows
  granat `#23405e` / `#7ba3cc`, not teal.
- `./scripts/admin-screenshots.sh` PNGs show sand/navy, hairline cards, rectangular semantic badges.
