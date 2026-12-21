# 0065 — Live links and the `/updates` channel

- Status: Accepted (2026-12-21, owner)
- Date: 2026-12-21
- Extends: [0062](0062-several-apps-per-server.md) (apps under `/{slug}`)

## Context

An app on an ordinary screen learned about a publish only after returning from the background or a
refresh, and the app behind an address never changed. Demos, kiosks, devices on a stand and tests
need one address whose content somebody changes centrally, at once, on every connected device.

## Decision

1. **Live link:** the table `app_aliases` maps an alias to an app and an optional first screen.
   `/{alias}/…` serves that app everywhere `/{slug}/…` does. Aliases share the namespace and rules of
   slugs; an app a link points to cannot be deleted. Server admins set links on the Apps page or with
   MCP `set_app_alias`. `GET /apps` lists links after the apps, with `aliasOf`.
2. **`WS [/{slug}]/updates`** sends `AppUpdate {app, revision, screen?}` after connecting and after every
   change. Another `app`/`screen` = start over from the home screen; another `revision` = something was
   published, refresh in place. Compare revisions for equality only. An address that serves nothing
   closes with `CANNOT_ACCEPT` (1003). Clients send nothing.
3. **Clients** keep the link's address, never the app behind it (`/connect` hands over the alias).
   `app-shell` listens while started, remembers the last message, and after a reconnect treats a
   different one as a change. A publish refreshes without a loading state (`ComposeCastNavigator.refresh`).

## Consequences

- One extra WebSocket per open app. `/screens/{id}/live` (data of one screen) stays separate.
- Changing a live link interrupts whatever people do in the app: it is meant for controlled devices.
- Older apps ignore the channel and see a changed link after their next request.

## How to verify it still holds

`LiveLinksTest` (server-app), `AppStoreTest`, `AppsPagesTest`, `ShellStateTest`, `ComposeCastClientTest`.
