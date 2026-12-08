# 0044 — Admin Screens: compact create bar replaces the two action-cards

- Status: Accepted
- Date: 2026-12-08

## Context

The Screens list opened with two large action-cards („Start from a template", „Create custom
components", owner 2026-12-06 „creating comes first"). Blind reviews of the granat mockup (Claude
Code, Antigravity) both flagged them as redundant with the side rail (which already lists
Templates/Components) and as landing-page/onboarding energy that pushes the actual list below the
fold on mobile. The owner approved compacting them (2026-12-08).

## Decision

Replace the two action-cards with a slim `.create-bar` toolbar of `.bar-link` links (same hrefs
`/admin/templates`, `/admin/components`, same `canEdit`/`hasComponents` gating, descriptions moved
to `title`). Creating stays above the list (owner intent preserved) but at tool weight, not hero
weight; the screens grid is visible without scrolling on mobile. Supersedes the action-cards-first
owner note and amends ADR 0043's „IA unchanged" bullet.

## Consequences

- `.action-cards/.action-card/.action-icon/.action-body/.action-title/.action-desc/.action-arrow`
  CSS removed; `brandIcon` macro kept for future use.
- Playwright assertion updated to `.create-bar a.bar-link` count 2.
- Future „creating" entry points go in the create bar, not new hero cards.

## How to verify it still holds

`./gradlew :server-admin:playwrightTest` (asserts the create bar); `screens.png` shows the slim bar
above the grid, no hero cards.
