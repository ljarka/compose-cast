# 0040 — Developers first, and a showcase of Remote Compose

- Status: Accepted (owner, 2026-12-06)
- Date: 2026-12-06
- Changes: [mission](../../specs/mission.md) (audience, success criteria, non-goals), [roadmap](../../specs/roadmap.md);
  amended by [0076](0076-showcase-of-remote-compose-first.md) (order of the two purposes, success criteria);
  defers [0025](0025-owner-app-built-by-github-actions.md); amends [0022](0022-android-only.md) (spike allowed)

## Context

After one month (282 commits, ~34k lines, `v0.9.8`) neither success criterion of the first mission
was met, and a review (owner, 2026-12-06) found the primary audience did not fit the product:

- The "non-developer app owner" had to run a VPS with Docker, a domain and HTTPS, create a keystore,
  set GitHub Actions secrets and pass Google Play's onboarding for new developer accounts. Anyone who
  can do that is effectively a developer; self-hosted and no-code for laypeople pull in opposite
  directions.
- Android only is acceptable for a developer adding server-driven screens to an Android app, not for
  a business that wants "its app" (it expects iOS too).
- The project rests on a `@RestrictTo` alpha API (ADR 0002): fine for developers who opt into an
  experiment, wrong for a promise of a production app to non-technical owners.
- The roadmap kept growing (feature flags, A/B tests, analytics, push, Supabase accounts, a full
  drawing tool) without one external user.

What the project does well is engineering on top of Remote Compose: a stable screen model, server
rendering with capability negotiation, data sources, live screens, a standalone Android SDK and
the largest verified knowledge base on RC behavior we know of (`docs/remote-compose.md`).

## Decision

1. **Primary audience: Android developers** (and their teams) who want server-driven screens in
   their own app, self-hosted: `sdk-android` in the app, the compose-cast server next to their
   backend. The admin panel stays as the **CMS for their team**: content editors change screens,
   data bindings and brand without a release. Building and publishing a whole app with no developer
   is **no longer a goal**.
2. **Second purpose: a showcase of Remote Compose.** compose-cast demonstrates what RC can do when
   documents are produced on a server: every group of the RC procedural catalog
   (`docs/remote-compose.md` → Procedural catalog) gets a demo screen + golden screenshot + verified
   notes, or a written reason why it cannot be shown. The demo app is the gallery.
3. **New success criteria (12 months):**
   1. *A real app uses it:* an Android app outside this repository (first candidate chosen by the
      owner) embeds `sdk-android` and serves at least one screen to its users from a compose-cast server.
   2. *First screen in under 30 minutes* — for a developer: from `docker compose up` to an own screen
      on a phone (roadmap B3, unchanged).
   3. *Remote Compose showcase:* every catalog group is demonstrated or explicitly marked not applicable.
4. **Roadmap changes:**
   - promoted (showcase track): T-018 canvas, T-017 stateful components, T-020 dynamic values,
     T-019 gestures/effects, T-021 native views via `Custom`, T-022 advanced RC; new T-066
     (showcase gallery + capability matrix);
   - new T-065 (first real integration, owner picks the app and screen);
   - `later`: T-010 app export, T-027 SDK-loaded images, T-028 offline cache, T-034 forms —
     each comes back when a real integration needs it;
   - `dropped`: T-046 (TV shows app built only in the admin), T-033 (rest of the AI assistant),
     T-035 (Supabase accounts), T-036 (push), T-037 (analytics), T-038 (feature flags / A/B);
   - T-057 component designer is **frozen** in its current state (it already showcases RC drawing).
5. **Non-Android players: one time-boxed spike (T-067), amending [ADR 0022](0022-android-only.md).**
   The `.rc` format is not Android-only: community players exist (`deanalvero/remotecomposeplayer-cmp`,
   Compose Multiplatform for Android/iOS/Web/Desktop; `camaelon/remotecompose-experiments`, C++/Skia
   and TypeScript; both pushed in the week of 2026-12-06). The spike plays the demo documents in them
   (desktop/headless first — no Xcode on the owner's Mac) and writes a compatibility table into
   `docs/remote-compose.md`. That is showcase work; **Android stays the only supported target** and an
   iOS SDK needs a new ADR backed by the spike's results.
6. ADR 0025 (owner's app built by GitHub Actions) is **deferred** with T-010: still valid if export
   comes back, not on the roadmap now.

## Consequences

- Fewer, deeper features: work goes to the SDK, the screen model, RC coverage and docs for
  developers, not to admin conveniences for laypeople.
- Version numbers: the project stays `0.x` while it depends on RC alpha; 1.0 is not a near target.
- `app-template`, `app-preview` and the `io.composecast.app` plugin stay (a zero-code app is a
  quick way for a developer to try a server); they get fixes, not new features.
- Dropped tasks keep their files as design notes; reviving one needs a real integration that asks
  for it and a roadmap change.

## How to verify it still holds

`specs/mission.md` names Android developers as the primary audience; the task queue has no `queued`
row for the dropped tasks; `docs/remote-compose.md` → Procedural catalog has a "Demonstrated" column
(added by T-066) with no empty cell.
