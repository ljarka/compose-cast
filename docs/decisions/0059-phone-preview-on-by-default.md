# 0059 — The admin's phone preview is on by default

- Status: Accepted (2026-12-19, owner)
- Date: 2026-12-19
- Amends: [0032](0032-phone-preview-rendered-by-robolectric.md) (the preview was an opt-in profile)

## Context

The editor's phone frame is drawn by the separate `preview-renderer` container (ADR 0032: a JVM with
the real player under Robolectric, ~800 MB RAM, linux/amd64 only). It was opt-in. A new install had
to uncomment `COMPOSE_PROFILES=preview` **and** `COMPOSECAST_PREVIEW_RENDERER_URL` in `.env`, or
the editor simply had no preview, with no hint why. The owner created a fresh admin for the
address book and found no preview: "why is this not on by default, I don't understand why this
configuration exists at all".

## Decision

1. **On by default.** The distribution `docker-compose.yml` starts `preview-renderer` without a
   profile (`scale: ${COMPOSECAST_PREVIEW_RENDERER:-1}`). The server image sets
   `COMPOSECAST_PREVIEW_RENDERER_URL=http://preview-renderer:8090`, the address of that service.
2. **One switch to turn it off:** `COMPOSECAST_PREVIEW_RENDERER=0` in `.env`. Compose then starts no
   renderer (scale 0), and the server ignores the URL (`previewRendererUrl`), so the editor has no
   frame. This is for small VPSs and ARM hosts, where the amd64 image is slow under emulation.
3. **A missing renderer explains itself.** If the preview is on but the renderer cannot be reached
   (e.g. an old `docker-compose.yml` with the profile, or a plain `docker run`), the frame shows
   the renderer address and both fixes: start the container, or set `COMPOSECAST_PREVIEW_RENDERER=0`.
4. Outside Docker (`./gradlew :server-app:run`) nothing changes: no URL, no frame, unless set.

## Consequences

- A default install uses ~800 MB more RAM, and on Apple silicon it pulls an emulated amd64 image.
  This is the price of the editor working out of the box; the switch is one line, documented in
  `example.env`.
- Existing installs: replacing `docker-compose.yml` with the release's copy starts the renderer
  automatically, and `COMPOSE_PROFILES=preview` is no longer needed (it is harmless). An old compose
  file shows the explanation in the frame.
- `verify.sh --docker` checks both defaults in the compose configuration (scale 1, and 0 with the
  switch). Its install smoke test runs without the renderer, because only the server image is built
  there.

## How to verify it still holds

- `./gradlew :server-app:test --tests '*PreviewRendererConfigTest*'`
- `./scripts/verify.sh --docker` (compose: renderer scale 1 by default, 0 with the switch)
- A fresh install (release `docker-compose.yml` + `example.env` as `.env`, admin mode) shows the
  phone frame in the screen editor with no `.env` edits.
