# T-022 — Advanced RC features: templates/nested docs, drag, sensors, particles, sound, 3D

Status: queued (after T-112) · Roadmap: P4, S8 · Depends on: T-012, T-017 · Module: protocol, sdk-server, sdk-android

## Goal

Cover the remaining RC capabilities so nothing the format can do is out of reach — baseline now
**alpha25** (gap audit 2026-12-07), not alpha23: reusable templates (macros, **nested documents**),
document shrinking (**DEFLATE `compress()`**), drag/swipe with continuous values, device sensors,
particle effects (now vectorized), sound, meshes, **3D scenes**, bitmap fonts, scheduled refresh.

## Why

Owner request (2026-11-07): support everything RC can do. The alpha23 APIs exist in `RcScope.kt`
(`defineMacro`/`inflate`, `addTouch`, `accelerometerX…`, `gyroscope…`, `magnetometer…`,
`ambientLightLevel()`, `createParticles`/`particlesLoop`, `remoteMesh2D…`, `createBitmapFont`,
`wakeIn(seconds)`) — [Procedural catalog](../remote-compose.md), row "Exotic". The
[gap audit](../remote-compose.md#alpha24alpha25-gap-audit--beyond-the-alpha23-catalog-verified-2026-12-07)
(2026-12-07, published alpha24/25 sources) adds: **nested documents** (`LAYOUT_RC_DOC = 121`,
`writer.rcDoc(url, RecordingModifier)` — writer-level, no `RcScope` DSL; `player.setRcResolver`
or inline `BinaryData TYPE_RC_DOC`; `MAP_FORWARD/REVERSE/BIDIRECTIONAL/HOST_ACTION` variable
mappings), **`compress()`** DEFLATE header tag (players load it since alpha21), **3D** (`scene3D { }`,
ops 110–120 + `VECTOR_EXPRESSION = 116`, ~25 primitives, lights/cameras/textures, software-rendered
in core, works inside `particlesLoop` → 3D particles), vectorized particles (`particlesLoopVec`,
`particlesComparisonVec`, `particleIndex`, `particleValueArrays`), sound renames (`addSound` →
`remoteSound`, `soundExpression` → `remoteSoundExpression`), `Modifier.onEvent` (dispatched events,
payload → floats, RPN condition), `remoteDataMap`/`remoteFunction`. Most are niche; each needs a
real screen to justify its model shape (ADR 0015: the model is the product, no speculative fields).

**Compatibility gate:** every new op (121, 110–120, 95/96, 109, …) **throws on alpha23 players**
(`RemoteComposeBuffer` parse loop); API-level negotiation cannot tell alpha23 from alpha25. Reuse
the capability signal designed in T-021 (amended ADR 0021) before emitting any of them; the
preview-renderer image must be on the alpha25 player. **alpha26 watch:** main switched the default
measure engine to `COMPOSITIONAL_MEASURE` and reverted dynamic PropertyBundle values — re-verify
behaviors 9/14/15/21 + goldens on upgrade (gap audit).

## Sub-items (split into separate tasks when one is picked)

1. **Templates / composition** (Etap 10 "Templates") — reusable server-side components first (model
   level, no RC); `defineMacro` to shrink documents; **nested documents** as the RC-native
   alternative (`rcDoc` + `setRcResolver` resolved through the SDK's fetch/cache, or inline
   `BinaryData`); **`compress()`** — measure size/latency gain (live frames ≈ 8.4 KB/frame today,
   ADR 0029). Needs a writer-level bridge like `RcInternals` (no DSL for `rcDoc`).
2. **Drag / swipe** — `addTouch` with a float variable: slider (done, behavior 22),
   carousel that stops on pages (done: `carousel`, T-106, behavior 42); open: swipe-to-dismiss card; **`Modifier.onEvent` /
   `EventManager`** as the generic dispatched-event mechanism (spike: who dispatches what).
3. **Sensors** — tilt/parallax effects (done: `modifier.tilt`, T-107, behavior 43); open: compass (`magnetometer*`).
4. **`wakeIn`** — periodic re-evaluation (countdowns) vs host-driven reload.
5. **Particles, sound** (done: confetti and four sounds after a gesture, T-108, behavior 44), **meshes, 3D primitives, bitmap fonts** — demo-only until a use case appears. Vectorized
   particle loops; `scene3D` primitives, 3D particles and mesh expressions.
   3D **models** are done (`model3d`, T-105); frame costs and the web player's limits are in
   [remote-compose.md, "3D scenes"](../remote-compose.md#3d-scenes-verified-alpha26-2026-12-23-t-105).

## Acceptance criteria (per sub-task)

Verified behavior in `docs/remote-compose.md`, model + renderer + screenshot + emulator check like
every component ([add-component.md](../playbooks/add-component.md)); capability gate respected for
post-alpha23 ops; T-066 matrix cell filled (demonstrated or not-applicable with reason).

## Out of scope

Anything requiring a custom renderer (rule 1); text input and map/video/webview native views
(T-021); PropertyBundle-based theming (wait for the alpha26 revert to settle).
