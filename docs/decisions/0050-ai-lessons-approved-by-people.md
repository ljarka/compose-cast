# 0050 — The screen AI keeps lessons from its fixed mistakes, approved by people

- Status: Accepted
- Date: 2026-12-17

## Context

The phone authoring chat (T-079) refused several AI answers in a row with the same error (owner,
screen `hive-mind`). The model never learnt why: refused turns were left out of its history, and
every new conversation starts from the same prompt. Of 11 refused turns stored on the owner's
server (2026-12-13…16), 10 came from **the prompt and the protocol disagreeing** (`gauge`/`progress`
`value` must be a string, the prompt says numbers are JSON numbers; `{{brand.*}}` allowed "in
colors" but refused in custom `args`), one from a plain model mistake (`switch` with `action`).

The model cannot change its weights. "Learning" can only mean text the server adds to its prompt.
Text written by a model from chat content, sent with every prompt to every screen and user, can
spread a wrong rule or an injected instruction, so it must not take effect on its own.

## Decision

1. **Feedback first** (`3495f9e`): the newest refused turn goes to the model with the server's
   problems appended, and a **Fix errors** button sends them as the next message.
2. **Lessons** (T-080): when a turn saves a valid screen right after a refused one, the server asks
   the model (one extra call) for one rule of at most 200 characters about the error, and whether
   the protocol should change instead (`protocolChange`). The lesson is stored **pending**
   (`ai_lessons`, schema v6) and appears as a card on that turn: **Remember** / **Dismiss**. Only
   the person who chatted decides there; editors also in Settings → AI lessons.
3. **Every lesson is tied to an error signature** `<component type>.<field>`, read by the server
   from the validator's path in the refused JSON (`problemSignatures`). Problems without one (broken
   JSON, missing title) teach nothing. One lesson per signature; a repeat counts an occurrence, and a still pending lesson moves its card
   to the newest turn that fixed the error (the person sees it where they are).
   The server, not the model, decides what a lesson is about: the text always names the type.
4. **Approved lessons go into every screen prompt** (phone chat and editor chat) as
   "Lessons learned on this server". At most **20** approved; approving one more deletes the
   **least used** (then least recently used, then oldest). Pending ones: the newest 20 kept.
5. **Counters:** a turn whose JSON uses a lesson's component type counts as a **use**; if its
   problems contain the lesson's signature, as a **repeat** ("helped" = uses − repeats). Shown in
   Settings with the last use.
6. **A protocol suggestion is never applied automatically.** It is shown on the card and in Settings
   for the developers; changing the protocol stays a normal task.

## Consequences

- Lessons are per server (database), not in the repository. Good ones should move into `ScreenAi.kt`
  (or the protocol) by a normal change; the Settings list is where to find them.
- Fixing a mistake costs one extra AI call, only when a new signature is fixed.
- The editor chat (`screen-ai.js`) uses and counts lessons but does not create them: its history
  lives in the browser, the server does not know a turn fixed a refused one.
- A dismissed lesson is deleted; the same error fixed again proposes it again.

## How to verify it still holds

`./gradlew :server-store:test --tests '*AiLessonStoreTest*' :server-admin:test --tests '*AiLessonsTest*' --tests '*MobileApiTest*' --tests '*SettingsPagesTest*'`
and `./gradlew :server-admin:playwrightTest` (Settings: approve, delete).
