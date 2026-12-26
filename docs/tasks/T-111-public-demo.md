# T-111 — A public address for the gallery

Status: queued (after T-110; needs the owner: host and address) · Roadmap: P2 (success criterion 2) · Depends on: T-110 · Module: distribution, docs

## Goal

"Try it" at the top of the README opens the gallery in a browser; the same address works in the Preview app.

## Why

`/play` exists since T-098, but the README does not mention it, so a visitor sees screenshots only.

## Design

- The published server image with `examples/demo` in files mode: read only, no admin panel, no accounts, no webhook.
- HTTPS with the Caddy profile of `distribution/docker-compose.yml`; memory capped (install playbook).
- The demo calls Open-Meteo and picsum.photos: keep the caches, and check that the page survives both being down.

## Needs the owner

Which host and address to use. Deploying is the owner's step or needs their go-ahead.

## Acceptance criteria

- The link opens the gallery on a phone and a desktop browser without a password.
- README: the link above the screenshots, the supported/community player difference in one sentence.
- A playbook says how to update the public server after a release.
