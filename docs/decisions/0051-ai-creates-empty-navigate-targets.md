# 0051 — The screen AI knows the app's screens and may create empty ones as navigate targets

- Status: Accepted (extends [0036](0036-ai-screen-authoring.md))
- Date: 2026-12-17

## Context

Owner, 2026-12-17: when the user asks in the phone chat that a tap opens another screen, the AI
should ask which screen, offer the existing ones and "a new screen"; a chat works on one screen, so
a new one is created **empty** and designed later in its own chat. Until now the prompt listed no
screens, so the AI guessed ids and produced links to screens that did not exist.

## Decision

1. Every screen prompt lists the app's other screens (`id ("title")`) as navigate targets
   (`screensPromptSection`). In the phone chat (questions allowed) the AI is told to ask a choice
   question with those ids plus **"New empty screen"** and a text question for its name when the
   target is not clear. Questions may now have up to 10 options.
2. The answer may declare `"newScreens": [{"id", "title"}]` (at most 3, free valid ids). After the
   change is saved, the server creates each as an **empty unpublished draft** (`ScreenDefinition(id,
   title)`). The AI never designs, publishes or changes another screen (ADR 0036 still holds for it).
3. A navigate target the AI **adds** must be an existing screen, `main`, a declared new screen or a
   binding; otherwise the answer is refused like any invalid one. Links already in the screen are
   not judged (they are the user's).
4. Undo of that change also removes the created screens while they are still the untouched empty
   drafts (not published, not edited). The chat shows an event per created screen
   ("Created the empty screen …", after undo "Undone: … was removed").

## Consequences

- The app navigates to an unpublished screen only after both are published; the event says so.
- The editor chat gets the same screen list and `newScreens` (no questions there).

## How to verify it still holds

`./gradlew :server-admin:test --tests '*ScreenAiNavigationTest*' --tests '*MobileNavigationTest*'`;
on the emulator `app-preview/maestro/navigation.yaml` (fake AI described in its header).
