# T-097 — Live links and `/updates`: change the app on every connected device

Status: done · Roadmap: components (owner request) ·
Depends on: T-090, T-093 · Module: protocol, server-store, server-app, server-admin, server-mcp, sdk-android, app-shell

## Goal

One address (`/live`) whose app a server admin can switch at any time; connected phones and browsers follow at
once. A publish also reaches apps that are already open on an ordinary screen.

## Design

`app_aliases` (schema v11), `LiveScreens.target/update`, `UpdatesRoute.kt`, "Live links" on the Apps page, MCP
`set_app_alias`, SDK `updates()` + `ComposeCastNavigator.refresh()`, `ShellUpdates.kt` in `app-shell`. Decision: [ADR 0065](../decisions/0065-live-links-and-updates.md).

## Done when

- Tests of the ADR pass; on an emulator a switched link shows the other app within a second, also when it was
  switched while the app was in the background, and a publish replaces the open screen without a spinner.
