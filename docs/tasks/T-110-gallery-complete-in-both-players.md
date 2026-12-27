# T-110 — The gallery works on a phone and in `/play`

Status: in progress (waits for the phone checklist) · Roadmap: P1 (success criterion 1) · Depends on: — · Module: server-app (demo), compat-tests, docs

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

## What the browser check found (2026-12-26)

- No screen linked from `main` is blank or an error. The behavior per group is in the matrix; the screens `carousel`,
  `tilt`, `search`, `dynamic`, `reactions` and `host` say in a sentence what does not work where.
- Fixed in `/play`: "Navigate with params" sent `+` for every space, and a `custom` action showed nothing.
- Buttons that did nothing in both players: those of `components` and `carousel` now show a message; `actions`, `controls`
  and `host` explain theirs.
- Not changed: `thickness` of `gauge` and `sparkline` is drawn in screen pixels, in both players: a line of 12 is
  12 dp wide on an ordinary monitor and under 5 dp on a phone (`Dashboard.kt`). A fix changes every app that uses them: the owner decides.

## Phone checklist (owner)

Install the demo app from this version, open each screen from the home screen, and note what differs.

| Screen | Do | Should happen | Result |
|---|---|---|---|
| Carousel | Swipe each row slowly, then with a quick flick; catch a page while it moves | One page per swipe, always at rest on a page; the dots or the bar follow | |
| Tilt | Tilt the phone left, right, forward, back; then turn the screen to landscape | Layers move by different amounts, the card turns; directions stay right in landscape | |
| Sound and confetti | Tap "Celebrate" and the four tiles; then mute the phone; then turn animations off in the system settings | A sound and confetti from the touched spot, four different sounds; muted: silent; no animations: no confetti | |
| Dynamic values | Tap + and − under "Plural forms" from 0 to 22 | The English and Polish words fit every number | |

## Acceptance criteria

- Every matrix row says how it behaves in `/play`; no screen linked from `main` is blank or an error there.
- The phone checklist is answered by the owner; what failed is fixed or has a task.
- Changed goldens were looked at.

## Out of scope

New components; the public address (T-111).
