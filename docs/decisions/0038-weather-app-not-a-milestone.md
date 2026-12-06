# 0038 — The weather app is no longer a milestone

- Status: Accepted (owner, 2026-12-06)
- Date: 2026-12-06
- Amends: [0017](0017-apps-in-own-repositories.md)

## Context

ADR 0017 named the external weather app ([ljarka/weather-app](https://github.com/ljarka/weather-app),
T-025) the first real app and Milestone 1: a separate repository with hand-written JSON screens,
deployed on a VPS. It served its purpose — it found framework gaps (rows/columns, compound lookups,
data-dir reload, release signing) and gave the performance numbers in the README — but only the
VPS-over-HTTPS step was left, waiting for a domain.

Since then the product moved to the admin panel: screens, data sources, templates and components are
built in `/admin`, and the mission's proof is a non-developer shipping an app built only there
(T-046). A JSON-only example repository no longer fits that concept. Owner, 2026-12-06: *"Aplikacja
pogodowa nie jest już kamieniem milowym."*

## Decision

1. The weather app is **not a milestone** any more. T-025 is `dropped`; roadmap step 0 ("Close
   Milestone 1") is removed. The README no longer shows it.
2. The remaining owner check — the published server installed on a VPS over HTTPS — is not lost: it
   belongs to roadmap step B3 (fresh VPS → own screen on a phone) and the T-023 checklist item.
3. The first proof of the product is **T-046** (TV shows app built only in the admin, roadmap F3).
4. ADR 0017's rules stay: this repository is the framework only, every real app lives in its own
   repository, and a missing feature is added generically, never as app code.
5. Generic weather content stays: the bundled **Weather template** (`app-templates`) and the demo
   `data` screen are demos of data sources, not the external app.

## Consequences

- Agents never pick T-025 and do not update the `ljarka/weather-app` repository.
- Historical references (history, measurements in `specs/tech-stack.md`, finished task files) keep
  naming T-025 as the source of those facts.

## How to verify it still holds

`grep -n "T-025" docs/tasks/README.md specs/roadmap.md` shows it only as `dropped`; the README has no
"Example app" section.
