# 0076 — The showcase of Remote Compose comes first

- Status: Accepted (goal: owner, 2026-12-26)
- Date: 2026-12-26
- Amends: [0040](0040-developers-first-and-remote-compose-showcase.md) — order of the two purposes, success criteria

## Context

[ADR 0040](0040-developers-first-and-remote-compose-showcase.md) put Android developers first and the
showcase second. A review on 2026-12-25 found that the work had gone the other way:

- The first integration (T-065) has waited for a release key and a distribution channel since 2026-12-22.
  The 30-minute install (B3) was never measured.
- Much of what was built since then shows Remote Compose or serves demos: 3D models, `carousel`, `tilt`,
  live links (0065), `/play` (0066), events to a webhook (0067, first used for a survey during a talk).
- Six of these features (T-096…T-101) were never in the roadmap, and `AGENTS.md`, the roadmap and the task
  queue named three different orders of work.
- The showcase itself has gaps: the README does not mention `/play`, there is no public address to open, and
  `carousel` and `tilt` have not run on a real phone.

## Decision

1. **First purpose: show what Remote Compose can do** when a server produces the documents. The demo app is the
   gallery; `/play` opens it in a browser; live links and events make it usable in a talk.
2. **Second purpose: self-hosted server-driven UI for Android developers.** The SDK, server and admin panel stay
   published and maintained. They get fixes, and features that a demo needs.
3. **Success criteria**, replacing those of 0040:
   1. *Complete:* every group of the procedural catalog is demonstrated and checked on a real phone, or marked not
      applicable with the reason.
   2. *One click away:* a public link in the README opens the gallery in a browser, with nothing to install.
   3. *Ready for a talk:* someone other than the author can present it from a written script.
4. **Waiting, not dropped:** the first real integration (T-065) and the 30-minute install (B3). They come back when
   the owner says so.
5. **A new capability is done when it is in the gallery**, has been checked on a phone, and its behavior in `/play`
   is written down.

Unchanged: Android is the only supported target (0022) and iOS stays an experimental sample (0041); Remote Compose
is the only wire format (0001); the project stays `0.x`; what 0040 dropped or deferred stays so.

## Consequences

- `/play` runs a community player that differs from Android's. The gallery has to say so where a visitor would
  otherwise see a broken screen.
- A public server needs an owner's host, and its limits matter more (0067, 0069).
- Admin panel work needs a reason in the showcase.

## How to verify it still holds

`specs/mission.md` names the showcase as the first purpose, and the roadmap's "Now" section matches the top of
`docs/tasks/README.md`.
