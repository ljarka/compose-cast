# Mission

> Part of the project constitution: **mission** (why) · [tech stack](tech-stack.md) (how) ·
> [roadmap](roadmap.md) (what and when). Read all three before starting a feature; change them
> together when one changes.

## Purpose

compose-cast **shows what AndroidX Remote Compose can do when its documents are produced on a server**: a gallery of
screens you can open on a phone or in a browser, change while people watch, and read about in verified notes. It does
so with a complete, working product: **self-hosted server-driven UI for Android developers**, with screens defined on
their own server (Kotlin DSL, JSON files or the admin panel), bound to their HTTP APIs and played natively through
`sdk-android`, so changing a screen never needs an app release
([ADR 0076](../docs/decisions/0076-showcase-of-remote-compose-first.md)).

## Target audience

| Who | Role | What they need from us |
|---|---|---|
| **Remote Compose explorers** (primary) | Developers who want to see what RC can do before using it, at a talk or on their own | A gallery one click away, honest notes on what works in which player, the source of every screen |
| **Presenters** | Show Remote Compose to a team or an audience, first of all the owner | Live links, `/play`, events, and a script to follow |
| Android developer / team | Adds server-driven screens to an Android app, or starts one on the app template | A standalone SDK (`io.composecast:sdk-android`), a stable screen model, one-command server install, clear docs |
| Content editor in that team | Changes screens, texts, data bindings and brand | The admin panel as a CMS: visual editor, drafts, preview on a phone, publish and rollback |
| Contributors and AI agents | Maintain the project long-term | Every decision written down, executable rules, screenshot tests |

When two of them want different things, the first two decide.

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
  players may be used to show the documents elsewhere (`/play`, the experimental iOS sample); they are not shipped
  as clients.
- **Platform features unrelated to UI** (accounts, push, analytics, A/B tests): use your own backend.

Open source and self-hosted only: no paid tier, hosted offering or closed modules are planned.

## What success looks like (12 months)

1. **Complete.** Every group of the RC procedural catalog is demonstrated in the demo app (screen + golden screenshot +
   verified notes) and checked on a real phone, or marked not applicable with the reason (T-110, T-022).
2. **One click away.** A public link in the README opens the gallery in a browser, with nothing to install (T-111).
3. **Ready for a talk.** Someone other than the author can present it from a written script (T-112).

Waiting since 2026-12-26, not dropped: a real app that uses the SDK (T-065) and a developer's first screen in under 30
minutes (roadmap B3).
