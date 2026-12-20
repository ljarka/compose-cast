# Mission

> Part of the project constitution: **mission** (why) · [tech stack](tech-stack.md) (how) ·
> [roadmap](roadmap.md) (what and when). Read all three before starting a feature; change them
> together when one changes.

## Purpose

compose-cast gives **Android developers self-hosted server-driven UI built on AndroidX Remote
Compose**: screens are defined on their own server (Kotlin DSL, JSON files or the admin panel), bound
to their HTTP APIs there, and played natively in their app through `sdk-android`. Changing a screen
never needs an app release. It is also a **showcase of Remote Compose**: what RC can do when its
documents are produced on a server, demonstrated, screenshot-tested and written down
([ADR 0040](../docs/decisions/0040-developers-first-and-remote-compose-showcase.md)).

## Target audience

| Who | Role | What they need from us |
|---|---|---|
| **Android developer / team** (primary) | Adds server-driven screens or flows to an existing Android app, or starts one on the zero-code `app-template` | A standalone SDK (`io.composecast:sdk-android`), a stable screen model, one-command server install, clear docs and an honest compatibility policy |
| Content editor in that team | Changes screens, texts, data bindings and brand after the developer integrated compose-cast | The admin panel as a CMS: visual editor, drafts, preview on a phone, publish and rollback |
| Remote Compose explorers | Want to see what RC can do before using it | A gallery of demo screens with golden screenshots and verified notes per RC capability (`docs/remote-compose.md`) |
| Contributors and AI agents | Maintain the project long-term | Every decision written down, executable rules, screenshot tests |

Success is measured by the primary user. Building and publishing a whole app with no developer is
not a goal any more (ADR 0040).

## Problem

Every change to a native Android screen needs a developer, a build and a store release, and users
update slowly. Server-driven UI solves this, but the available options are a custom renderer you
maintain yourself, a hosted vendor, or a cross-platform engine with its own runtime. Remote Compose
is Google's own document format and player for exactly this, but it is alpha, low-level and has no
server, screen model, data binding or editor around it.

## Value proposition

- **No release for screen changes:** screens are edited and published on the server; installed apps
  show the new version on the next load (or live, over a WebSocket).
- **Native, not a web view:** documents are played by AndroidX Remote Compose, Google's own player.
- **Own it:** open source (Apache 2.0), self-hosted next to your backend with one `docker compose up`;
  your data, keys and screens stay yours.
- **Real data:** screens bind to any HTTP JSON API on the server; API keys never reach the app.
- **RC done for you:** a validated screen model, rendering per client capabilities and a verified
  record of how RC actually behaves, release by release.

## Guiding principles

1. **The screen model is the product; wire formats are adapters.** One serializable
   `ScreenDefinition` is written by JSON, DSL and the admin panel alike (ADR 0015). Android uses
   Remote Compose only, never a custom renderer (ADR 0001).
2. **Never break an app in users' hands.** The server renders for the capabilities each client
   reports; an invalid edit is rejected or keeps the previous version live.
3. **Configuration, not code, per screen.** Screens, data sources and brand are configuration on
   the server, editable in the admin panel; apps live in their own repositories (ADR 0017).
4. **One server = one team.** Everyone runs their own server; the install is as simple as
   Immich's (ADR 0018). One server holds one or more apps of that team under `/{slug}`, like apps on
   one Google Play developer account; a single-app server works as before (ADR 0062).
5. **Interaction on the device where possible** (RC variables, expressions, states), so the app
   stays fast without a round trip.
6. **Verified, written down.** Every visual change is screenshot-tested and checked on a device;
   every decision is an ADR, so agents and people can maintain the project long-term (ADR 0009).

## Non-goals

- **No-code app builder for non-developers.** Exporting and publishing a whole app with no developer
  (store accounts, signing, release pipeline) is not a goal (ADR 0040).
- **Multi-tenant SaaS.** We do not run a shared hosted service; there is no account on "our"
  server, no sign-up and no isolation between strangers. Several apps on one server belong to one
  team (ADR 0062).
- **Supported iOS and web clients.** Android is the only supported target (ADR 0022). Community
  players for other platforms may be tested as showcase work (T-067), not shipped.
- **Platform features unrelated to UI** (accounts, push, analytics, A/B tests): use your own backend.

Open source and self-hosted only: no paid tier, hosted offering or closed modules are planned.

## What success looks like (12 months)

1. **A real app uses it.** An Android app outside this repository embeds `sdk-android` and serves at
   least one screen to its users from a compose-cast server (T-065).
2. **First screen in under 30 minutes.** A developer goes from `docker compose up` to an own screen on
   a phone (preview app or their app) in under 30 minutes, following only the docs (roadmap B3).
3. **Remote Compose showcase.** Every group of the RC procedural catalog is demonstrated in the demo
   app (screen + golden screenshot + verified notes) or marked not applicable with the reason (T-066).
