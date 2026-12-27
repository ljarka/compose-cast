# 0074 — `include`: one screen as a part of others, put together on the server

- Status: Accepted (2026-12-25; the owner picked the feature, the details were chosen while implementing)
- Date: 2026-12-25
- Builds on: [0008](0008-server-side-data-sources.md), [0015](0015-screen-model-is-the-product.md)

## Context

A footer, a help box or a product card is often the same on many screens, and each screen had its own copy. A custom
component (ADR 0033) is raw Remote Compose JSON: it cannot hold our components and cannot load data.

Remote Compose has nested documents of its own (`LAYOUT_RC_DOC`), but only since alpha25, the app would have to fetch every
part, and a value on the device is not shared between a document and the one inside it.

## Decision

1. **A component `include {screen, params}`** takes the components of any other screen of the app. There is no new kind of
   thing to manage: a part is a screen, with drafts, history and a preview.
2. **The server puts them together on the screen model**, before rendering (`Includes.kt`). The app gets one document and
   needs no update.
3. **The included screen is bound like a request of its own**: its `params` come from the include, it loads its own data
   (several includes at the same time) and shows its own `error`. Names of data sources cannot clash.
4. **What the document holds once is shared**: `values`, `host`, `plurals`, text fields and visibility ids. The
   same name must be declared alike, two text fields with one name are refused.
5. **Its title, toolbar, padding and `live` are left out**; they belong to a whole screen.
6. **Checked before anything is served**: unknown screens, circles, params. So a published screen that others include cannot
   be removed, and a change of it that would break them is not published.

## Consequences

- Publishing a part changes every screen that includes it, at once. The panel does not list those screens yet.
- A preview shows the published version of a part, not its draft.
- A static screen stays rendered once, unless one of its parts reads params or data.
- A dynamic screen (Kotlin, built per request) can include others but cannot be included.
- Two uses of a part with a switch or a stepper on one screen move together, as they share the value.

## How to verify it still holds

`IncludeTest` in `sdk-server`, `AdminScreensTest` (publish, delete, previews), `include.png`.
