# T-112 — A script for showing Remote Compose in a talk

Status: queued (after T-111) · Roadmap: P3 (success criterion 3) · Depends on: T-110, T-111 · Module: docs, examples

## Goal

Someone who did not build compose-cast can present it: what to open, what to tap, what to say, what to do when the
network fails.

## Why

Live links (T-097), `/play` (T-098) and events (T-099) were built for this, but only their ADRs describe them and
nothing shows them together.

## Design

- `docs/guides/show-remote-compose.md`: a walk of about 15 minutes through the gallery, from a static screen to one
  that changes on every phone in the room, with the claim each step proves.
- A live step for the audience: a live link as a QR code, switched during the talk; a survey whose answers arrive
  through the webhook. Reuse the owner's first survey if it can be public.
- Short recordings (GIF or video) of what a screenshot cannot show, for the README and as a fallback without network.

## Open questions

How long the owner's talks are and in which language; whether the survey's backend can be published.

## Acceptance criteria

- A dry run from the script alone, on a fresh server, with the time written down.
- The README shows at least one recording.
