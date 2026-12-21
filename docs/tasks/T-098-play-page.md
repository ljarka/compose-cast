# T-098 — `/play`: an app in the browser

Status: done · Roadmap: components (owner request) ·
Depends on: T-097 · Module: server-app, server-admin

## Goal

Open a server-driven app from a link in any browser, without the admin panel, also inside another page.

## Design

`PlayPage.kt`, `resources/play/`, `RcPlayerAssets` (was `RcPlayerProxy`), player 4.16.0 → 4.19.0. Decision: [ADR 0066](../decisions/0066-public-play-page.md).

## Done when

- The page plays screens with toolbar, tabs, back stack, live updates and events in Chromium and WebKit.
