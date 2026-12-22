# 0066 — `/play`: an app in the browser

- Status: Accepted (2026-12-21, owner); §2 amended by [0068](0068-play-password.md)
- Date: 2026-12-21
- Amends: [0046](0046-vendored-admin-assets.md) (player assets now also served publicly); [0022](0022-android-only.md) stays

## Context

Showing an app to somebody without an Android phone needed the admin panel (login) or a video. The
community Wasm player already ran inside the panel's interactive preview.

## Decision

1. `GET [/{slug}]/play` is a page with a small client in plain JavaScript (`server-app` resources
   `play/`): toolbar, tabs, back stack, live screens, `/updates` and `/events`, on the same public
   endpoints as the Android SDK. `?frame=0` drops the phone frame, `?theme=light|dark`, `?screen=`.
2. It is **as public as the app's screens**: no login, no cookies, and any site may frame it.
3. The player files are served under `/play/player/{version}/` by `RcPlayerAssets`, shared with the
   panel: downloaded once from unpkg, in admin mode kept in `<data dir>/cache`.
4. It is a **preview, not a supported client**: Android stays the only one (ADR 0022).

## Consequences

- The player needs 4.18.2 or newer: older ones refuse a document with text input (opcode 60).
- The player draws text fields but does not edit them, so the page asks for `{{inputs.x}}` in a dialog.
- It takes whole documents only: an update of a live screen is fetched whole, at most twice a second.
- The first visit after an upgrade downloads about 22 MB on the server; without internet it fails.

## How to verify it still holds

`LiveLinksTest` (headers, 404), and by hand: `/play` of each app in Chromium and Safari.
