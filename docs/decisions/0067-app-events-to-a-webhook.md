# 0067 — App events go to a webhook

- Status: Accepted (2026-12-21, owner)
- Date: 2026-12-21
- Extends: [0042](0042-mixed-apps-host-variables-and-events.md) (`event` action)

## Context

An `event` action reached only the native code of an app that embeds the SDK. In `app-shell` it did
nothing, so a server-driven app could not send anything to the team's backend (votes, forms, orders).

## Decision

1. `app-shell`, `/play` and the iOS sample send an `event` to `POST [/{slug}]/events` as
   `AppEvent {name, args, value?, screen?, clientId?}`. Apps with their own `onActionValue` are unchanged;
   they can call `ComposeCastClient.sendEvent`.
2. The server posts it with `app` added to **one webhook per app**, set by app admins in Settings, with
   one optional header whose value may use `{{secret.NAME}}`. No webhook = 404, and the app stays silent.
3. The webhook may answer `{"action": …}` with `navigate`, `reload` or `open_url`; the app performs it
   unless the user has moved on. Other actions and unreadable answers count as none.
4. **Limits:** 8 KB body, names `[A-Za-z0-9_.-]{1,64}`, 10 events/s per installation (burst 30), 64
   webhook requests at once per server, 5 s timeout, 64 KB answer, no redirects, and private hosts only with
   `COMPOSECAST_ALLOW_PRIVATE_IMAGE_HOSTS`. Failures are logged without the URL and answered with 502.
5. **MCP cannot set the webhook:** an agent must not be able to redirect what people type.

## Consequences

- Events are **not authenticated**: anyone who knows the address can send them, and `clientId` (a random
  id per installation, no device data) can be made up. Do not use it to authorize anything.
- Nothing is stored or retried: the webhook is the source of truth.
- Validation and storage of forms (T-034) stay in the team's backend.

## How to verify it still holds

`LiveLinksTest`, `HttpWebhookTest`, `SettingsPagesTest`, `AppMessagesTest`.
