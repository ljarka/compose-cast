# T-104 — `GET /version` reports the real release

Status: queued (after T-102) · Roadmap: I3 (gap from T-065) · Module: server-app

## Goal
A developer can read the server's release and put the same number into `composecast` in the app.

## Why
The SDK guide and app template say "`composecast` = your server's release", but `GET /version`
answers a hardcoded `serverVersion: "1.0.0"` (`Routing.kt`); only the Docker image labels tell.

## Acceptance criteria
- The released image answers its tag without `v`; a local build says it is a development build.
- The SDK guide says where to read it.

## Docs to update
`server-app/AGENTS.md`, `docs/guides/android-sdk.md`, `docs/history.md`.
