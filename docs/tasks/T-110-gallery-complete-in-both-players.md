# T-110 — The gallery works on a phone and in `/play`

Status: ready · Roadmap: P1 (success criterion 1) · Depends on: — · Module: server-app (demo), compat-tests, docs

## Goal

A visitor can open every screen of the demo `main` in the Android app and in `/play`, and never meets a broken or
dead one without an explanation ([ADR 0076](../decisions/0076-showcase-of-remote-compose-first.md)).

## Why

The capability matrix says which screen shows a group, not where it works. Known gaps in the browser: `carousel`
does not stop on pages and its dots stand still, `tilt` does not move, text is typed in a dialog
([remote-compose.md](../remote-compose.md)). `carousel` and `tilt` have never run on a real phone.

## Steps

1. Open every screen linked from `main` in `/play` in headless Chromium (one viewport); note what differs from the
   golden.
2. Add a column "In `/play`" to the capability matrix in `docs/remote-compose.md`: works / differs: how / not
   available. Keep "Demonstrated" last: `check-docs.sh` checks the last cell.
3. Where a screen cannot work in the browser, say so on the screen itself in one sentence (demo Kotlin +
   `examples/demo`, byte-identical), or report the gap to rc-players if the owner agrees.
4. Write the phone checklist for the owner: one line per screen that no device has run, with what to do and what
   should happen. Record the answers in the matrix and tick them in the feature checklist.
5. `app-template/maestro/showcase.yaml` reaches the screens added since T-066.

## Acceptance criteria

- Every matrix row says how it behaves in `/play`; no screen linked from `main` is blank or an error there.
- The phone checklist is answered by the owner; what failed is fixed or has a task.
- Changed goldens were looked at.

## Out of scope

New components; the public address (T-111).
