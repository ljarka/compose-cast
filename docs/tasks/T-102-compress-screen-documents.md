# T-102 — Compress screen documents on the wire

Status: ready · Roadmap: I3 (gap from T-065) · Module: server-app, sdk-android

## Goal
A client that accepts gzip gets screen documents compressed.

## Why
The server installs no compression: the Address-book list is 136,132 bytes on the wire and 27,688
with `gzip` (measured 2026-12-22), and it is fetched on every cold start.

## Design
Ktor `Compression` for the document and JSON responses (default app and `/{slug}`). Check first how
it treats the `ETag`/`If-None-Match` revalidation the SDK relies on, and that the SDK's OkHttp
engine asks for and decodes gzip by itself. Live WebSocket frames are out of scope.

## Acceptance criteria
- `Accept-Encoding: gzip` → `Content-Encoding: gzip`; without it the bytes are unchanged.
- An unchanged screen still answers `304`; test for both.
- The demo app and `/play` show screens from the server on the emulator / in the browser.

## Docs to update
`server-app/AGENTS.md`, `docs/history.md`.
