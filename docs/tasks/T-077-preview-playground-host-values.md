# T-077 — Preview playground: set host values and theme in the admin phone preview

Status: later · Roadmap: G4 follow-up / I2 (idea from the Kobento review, 2026-12-11) · Depends on: T-068 (done), T-048 (done) · Module: server-admin, preview-renderer, docs

## Goal

The phone preview in the screen editor gets a small panel listing the screen's **host values**
(the `host` block, [ADR 0042](../decisions/0042-mixed-apps-host-variables-and-events.md)). Each one
has an input prefilled with its default. Changing a value re-renders the preview with it. The
existing light/dark switch moves into the same panel. A developer can see what the screen will
look like with the values their app sends (cart count 0 / 12 / 999, a long user name) before they
write any native code.

## Why

- Mixed apps (T-068) made host values part of the contract between a screen and the app. Today
  the preview only shows the defaults, so overflow and empty states only show up on a device.
- [Kobento](https://github.com/kobento) does this on every published page: a playground with theme,
  size and density controls and a "host variables" panel. Its TypeScript player exposes the
  contract as `createHostApi(player)`: `variables()` lists the names and types a document declares,
  plus `set`, `get`, `onAction` and `onChange` (`kobento-ts` `src/web/HostApi.ts`, `668f21e`). We
  don't need their player. Our list comes from the screen model, which already declares every host
  variable with its type and default.
- Showing which app events a screen can send (`Action.Event` names + value binding) in the
  same panel documents the other half of the contract.

## Design

- **Source of the list:** the screen model's `host` block (names, `float`/`text`, defaults), not the
  RC bytes, so no RC API is needed in `server-admin` (rule 2).
- **Rendering with values:** the preview renderer plays documents through `ComposeCastScreen`, so it
  can pass a `ComposeCastHostState` (public SDK API). `POST /render` gets an optional
  `host` parameter (JSON object, sizes capped); `Renderer` sets the values before `waitForIdle`.
  `PhonePreview.kt` forwards the values, and the preview ETag/cache key includes them.
- **UI (granat + piasek, ADR 0043):** a collapsible "Host values" section under the phone frame;
  one input per variable (number or text), "Reset to defaults"; HTMX re-renders the preview on
  change (debounced). A read-only list of app events the screen can emit (name, args, value
  binding). Nothing is saved: the values are preview-only.
- Size/density controls (Kobento's other playground knobs) are out of scope: the renderer has one
  phone size (`preview-renderer/AGENTS.md`; a tablet frame is a separate decision).

## Steps (files to touch)

1. `preview-renderer`: `RenderServer` parses `host`, `Renderer` applies it via `ComposeCastHostState`;
   `RendererTest` case (a host text value changes pixels).
2. `server-admin`: `PhonePreview.kt` / `PhoneRenderer.kt` / `PreviewCache.kt` forward + key; the
   editor template gets the panel; `docs/admin-ui-map.md` IDs.
3. Playwright test: change a host value → the preview image URL/ETag changes; reset restores it.
4. Guide: a short paragraph in `docs/guides/android-sdk.md` → Mixed apps ("try values in the admin
   preview").

## Acceptance criteria

- On the demo `host` screen, typing a long name or a cart count of 999 shows up in the preview
  within one render.
- Screens without a `host` block show no panel (only the theme switch), and their preview bytes
  and ETags don't change.
- Renderer unavailable → the panel stays, and the existing "No phone preview" placeholder appears.

## Verification

`./scripts/verify.sh`, `./gradlew :server-admin:playwrightTest`, a look at the preview PNGs with
two different host values.

## Docs to update

`server-admin/AGENTS.md`, `preview-renderer/AGENTS.md`, `docs/admin-editor.md`,
`docs/admin-ui-map.md`, `docs/history.md`, `docs/feature-checklist.md`.

## Out of scope

Saving value presets per screen; size/density/tablet frames; running Kobento's web player in the
admin (it misses features we need, see `docs/remote-compose.md` → Community players).
