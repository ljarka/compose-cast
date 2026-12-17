# T-082 — Navigation in the AI chat: ask for the target screen, create an empty one

Status: done · Roadmap: T-079 follow-up (owner request 2026-12-17) · Module: server-admin

## Goal (owner)

"A tap on this opens a screen" in the phone chat: the AI asks which screen and offers the app's
screens plus creating a new one; a chat works on one screen, so the new one is created empty and
designed later in another chat. Decision: [ADR 0051](../decisions/0051-ai-creates-empty-navigate-targets.md).

## Done

- `ScreenAiNavigation.kt`: `screensPromptSection` (screens + how to ask), `parseNewScreens`,
  `navigateTargets`, `unknownNavigationProblems`; `screenAiTurn` adds the section, validates and
  creates `newScreens` as empty drafts, records them for undo (`ScreenAiUndoRequest.createdScreens`);
  phone chat events `created_screen:<id>`; `MAX_QUESTION_OPTIONS` 6 → 10.
- Tests: `ScreenAiNavigationTest`, `MobileNavigationTest` (shared `MobileChatTestBase`); emulator:
  `app-preview/maestro/navigation.yaml` (2026-12-17, screenshots looked at: chips, created event, list).

## Follow-ups

- Chips show screen ids; titles would read better (needs label ≠ value in the question format).
