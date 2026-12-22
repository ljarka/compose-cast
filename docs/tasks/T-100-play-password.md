# T-100 — A password for `/play`

Status: done · Roadmap: components (owner request) ·
Depends on: T-098 · Module: server-app, server-admin, server-store

## Goal

A server admin locks every `/play` page with one password, set in "Live links" on the Apps page.

## Design

`PlayPassword.kt`, `PlayPage.kt`, `resources/play/unlock.html`. Decision: [ADR 0068](../decisions/0068-play-password.md).

## Done when

- A locked page opens with the password, also in a frame on another site; phones are not affected.
