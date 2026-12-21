# T-099 — App events to a webhook

Status: done · Roadmap: components (owner request) ·
Depends on: T-068, T-097 · Module: protocol, sdk-server, server-app, server-admin, sdk-android, app-shell

## Goal

Buttons and text inputs of a no-code app reach the team's own backend, which decides what the app shows next.

## Design

`AppEvent`/`AppEventReply`, `EventsRoute.kt` (`EventForwarder`, `EventTarget`), `HttpWebhook`, webhook fields in
Settings, SDK `sendEvent`, event sender in `app-shell`, the same in `/play` and the iOS sample. Decision: [ADR 0067](../decisions/0067-app-events-to-a-webhook.md).

## Done when

- Tests of the ADR pass; on an emulator a typed text and a vote reach a local webhook and the answer navigates.
