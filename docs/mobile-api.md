# Phone authoring API (`/admin/api/mobile`)

The JSON API behind the Preview app's authoring chat (T-079,
[ADR 0047](decisions/0047-a2ui-only-for-the-authoring-chat.md)). Code: `server-admin`
(`MobileApi.kt`, `MobileChat.kt`, `ChatA2ui.kt`, `ScreenAiTurn.kt`); history: `server-store`
(`ScreenChatStore`, table `screen_chat_turns`). Tests: `MobileApiTest`, `ScreenChatStoreTest`.
Mounted only in admin mode, and only when `server-app` passes a `ScreenChatStore` (it always does).

## Endpoints

All bodies are JSON. Every route except `login` and `logout` needs `Authorization: Bearer <token>`.
Authentication is **per server** (switching apps in the Preview app never signs out); app-scoped
routes live under `/admin/api/mobile/apps/{slug}/…` (legacy `/screens…` and `/brand` routes without
`/apps/{slug}` target the server's default app).

| Endpoint | Body | Answer |
|---|---|---|
| `POST /admin/api/mobile/login` | `{email, password}` | `{token, email, role, expiresAt, apps: [{slug, name, default, role, canEdit}]}` |
| `POST /admin/api/mobile/logout` | – (the bearer header) | 204; the token is revoked, all of the user's previews stop |
| `GET /admin/api/mobile/me` | – | `{email, role, apps: [{slug, name, default, role, canEdit}], templates: [{id, name}]}` |
| `POST /admin/api/mobile/apps` | `{slug, name, template?}` | server admin-only (403 `needs_admin`); 201 + `{slug, name, default, url, apps: [{slug, name, default, url}]}` (409 `exists`, 422 `invalid_app`) |
| `POST /admin/api/mobile/lessons/{lesson}/approve` · `…/dismiss` | – | 204; server-wide AI lesson decision (T-080, ADR 0062) |
| `GET /admin/api/mobile/apps/{slug}/brand` (or `/brand`) | – | `{colors, effective: {light, dark}, canEdit}`: the app's light/dark brand colors and effective defaults (`canEdit` is true for app/server admins only) |
| `PUT /admin/api/mobile/apps/{slug}/brand` (or `/brand`) | `{primaryColor, secondaryColor, backgroundColor, …}` | app/server admin-only (403 `needs_admin`); saves the brand colors and rebuilds every screen of the app |
| `GET /admin/api/mobile/apps/{slug}/screens` (or `/screens`) | – | `{appSlug, appName, role, canEdit, screens: [{id, title, status, home, isNew}]}`: empty unpublished drafts (`isNew: true`, e.g. created from the chat) first, newest on top, then the rest in the panel's order; `status` = `published` \| `draft` \| `unpublished` |
| `POST /admin/api/mobile/apps/{slug}/screens` (or `/screens`) | `{id, title?}` | 201 + one screen entry (403 `read_only` when the user has viewer-only access to the app) |
| `GET /admin/api/mobile/apps/{slug}/screens/{id}/chat` | – | chat state (below) |
| `POST /admin/api/mobile/apps/{slug}/screens/{id}/chat` | `{message, imageBase64?, imageMime?}` (≤ 4000 chars; image: PNG/JPEG/WebP ≤ 5 MB, then the text may be empty, T-083) | chat state after one AI turn |
| `POST /admin/api/mobile/apps/{slug}/screens/{id}/undo` | – | chat state after undoing the newest AI change |
| `POST /admin/api/mobile/apps/{slug}/screens/{id}/publish` | – | chat state after publishing the draft |
| `POST /admin/api/mobile/apps/{slug}/screens/{id}/home` | – | sets a published screen as home; answers `{screens: […]}` (422 `not_published` for an unpublished draft) |
| `DELETE /admin/api/mobile/apps/{slug}/screens/{id}` | – | removes a non-home screen (and its chat history); answers `{screens: […]}` (422 `cannot_delete` for the home screen) |
| `POST /admin/api/mobile/apps/{slug}/screens/{id}/lessons/{lesson}/approve` · `…/dismiss` | – | chat state after Remember / Dismiss of a lesson of this chat (T-080, ADR 0050); 404 for another user's lesson |
| `GET /admin/api/mobile/apps/{slug}/screens/{id}/turns/{turn}/image` | – | the inspiration image sent with that user message (its own type; T-083, [ADR 0052](decisions/0052-inspiration-images-in-the-phone-chat.md)); 404 for another user's turn or a message without one |
| `GET /admin/api/mobile/apps/{slug}/screens/{id}/turns/{turn}/document` | – | the Remote Compose document of the screen as that turn saved it (`application/octet-stream`, rendered by `ScreenPublishing.document`: live brand, real data); 404 for another user's turn or a turn without a screen |

**Chat state** = the whole conversation of the signed-in user about the screen, so the app just
re-renders it after every call:

```json
{"screenId": "events", "title": "Events", "status": "unpublished",
 "previewId": "__preview-…", "previewError": null,
 "turns": [
   {"id": 1, "role": "user",  "text": "Make an events screen", "problems": [], "undone": false, "createdAt": "…", "a2ui": []},
   {"id": 2, "role": "agent", "text": "Here you go.", "problems": [], "undone": false, "hasPreview": true, "createdAt": "…", "a2ui": [ …A2UI v0.9 messages… ]},
   {"id": 3, "role": "event", "text": "Published: apps get this version from their next request.", …}
 ]}
```

- `previewId`: a draft preview (ADR 0027, one per user and screen, ADR 0030) of the draft, else the
  live version: the screen **as it is now**, shown before the first agent turn. Null with
  `previewError` when it cannot render.
- `hasPreview`: the turn saved a screen; its own version is `…/turns/{id}/document` (the A2UI
  `ScreenPreview` below). So the history shows every version, each as a real RC document.
- `hasImage` (user turns): the user sent an inspiration image with it: `…/turns/{id}/image`. Only
  the newest image of the conversation goes to the model (with its message, on every turn).
- `text` of an agent turn is the model's prose without its fenced JSON (like `screen-ai.js`).
- `problems`: the model's answer was not a valid screen; nothing was saved.

**Errors**: `{"error": "<message for people>", "code": "<for the app>"}`. Codes: `https_required`
(400), `rate_limited` (429), `wrong_credentials` (401), `needs_editor` / `read_only` / `needs_admin` (403), `unauthorized` (401,
sign in again), `unknown_app` / `not_found` (404), `exists` (409), `invalid_id` (422), `empty` / `too_long` (400),
`invalid_image` (400), `ai_not_configured` (400), `ai_failed` (502), `conflict` (409, the screen changed meanwhile),
`nothing_to_undo` / `nothing_to_publish` (409), `publish_failed` / `invalid` / `not_published` / `cannot_delete` (422).

## A2UI: every agent turn is a surface ([ADR 0048](decisions/0048-agent-turns-as-a2ui-surfaces.md))

Built by the server (`ChatA2ui`), never by the model: deterministic and tested. Format facts in
[a2ui.md](a2ui.md). One surface per agent turn, id `turn-<turn id>`, rebuilt on every answer, in the
compose-cast catalog **`urn:composecast:a2ui:chat:v1`** = the A2UI basic catalog plus
`ScreenPreview`. User messages and events have no surface (`a2ui: []`): the app draws them.

Root `Column` of a surface, top to bottom:

| Component | When | What the app does |
|---|---|---|
| `Text` `reply` | always | the model's prose (no fenced JSON) |
| `Text` `problem-<n>` (caption) | the answer was not a valid screen | – |
| `Text` `undone` (caption) | the turn was undone | – |
| `ScreenPreview` `preview`, property `turn` | the turn saved a screen | plays `…/turns/{turn}/document` with the RC player |
| `Card` `questions`: `ChoicePicker` (chips) / `TextField` + `Continue` (`answer`) | latest turn asked clarifying questions | initializes surface data model via `updateDataModel`; `Continue` sends resolved answers as the next message |
| Suggestion `Button`s (≤ 3) | last agent turn | event `suggest`, context `{text}` → sends `text` as the next message |
| `Card`: "Publish “id” to every app?" + Undo (`undo`) + Publish (`publish`, context `{screenId}`) | the turn whose change is still the draft | `POST …/undo`, `POST …/publish` |
| `Card` `lesson`: the rule, optional "Suggested protocol change…", Dismiss (`lesson_dismiss`) + Remember (`lesson_approve`), context `{lessonId}`; approved: caption "Lesson saved: …" | the turn that fixed a refused answer and taught the AI a lesson (T-080) | `POST …/lessons/{id}/dismiss` / `…/approve` |
| `ChoicePicker` `target` = the app's screen ids + "New empty screen", `TextField` for the new name | the AI asks where a tap should navigate (T-082, ADR 0051) | the answer is sent as the next message |
| `Card`: "Nothing was saved…" + Undo (`undo`) + **Fix errors** (`suggest`, context `{text}` = "Fix these errors…" + the problems, ≤ 4000 chars) | the newest turn, when it failed validation | `POST …/undo` / sends `text` as the next message |

The card is the confirmation: the user's tap on Publish is the explicit act (ADR 0036: the AI never publishes).

## Rules and why

- **Token = the panel's session.** The same random 256-bit token and `sessions` row as the cookie
  (only its SHA-256 stored), 7-day TTL, revoked by logout. No second auth system to secure.
- **Same login rules as `/admin/login`:** timing-safe, one message for a wrong email or password, the
  same `LoginRateLimiter` instance (failures in the panel and the app add up).
- **Same transport rule, for login and every bearer call:** HTTPS (or `X-Forwarded-Proto: https`),
  loopback, or `COMPOSECAST_ADMIN_ALLOW_HTTP=true`. Otherwise `https_required`: over plain HTTP the
  password and the token travel unencrypted (owner, 2026-12-12).
- **Viewers are refused at login and on all bearer routes** (403 `needs_editor`; at login the
  session is revoked at once): chat, undo, publish and reading chat/preview endpoints are for
  editors and admins only (owner, 2026-12-12), including if a role is lowered while a token is valid.
- **History on the server** (owner, 2026-12-12): one conversation per screen and user, so it survives
  a reinstall and another phone; the app sends only the new message. The model gets the stored turns
  without events and without undone exchanges, the newest 20 (`MAX_CHAT_HISTORY`), trimmed to
  `MAX_HISTORY_MESSAGES` (16) while always starting with a user message. Deleting a screen
  or a user deletes its turns.
- **Provider-side PII redaction warning:** some OpenAI-compatible gateways (such as OpenRouter's
  Sensitive Info / Presidio PII guardrail) scan incoming message text before forwarding and can
  false-positive on short non-English messages, replacing them with placeholders like
  `[PERSON_NAME]` before the model ever sees them. When the model replies with a question or
  invalid screen citing such a placeholder that did not appear in the user's message, the server
  appends a diagnostic `event` turn pointing to the provider's PII guardrail settings (excluded from
  `modelHistory`).
- **Invalid answers stay, failures don't:** an answer with `problems` is stored (the model can fix it
  next turn, like the editor chat: while it is the newest turn, `modelHistory` sends it with the
  problems appended; older or undone failures are left out so broken JSON does not spread. Before
  2026-12-17 every failure was left out, so the model never learnt why it was refused and repeated
  the same "Unexpected JSON token" error on every message). Decoder problems are shown without
  kotlinx's offset and "JSON input" dump (`readableProblem`): the offset counts in the server's
  merged JSON, which neither the model nor the user saw; "at path" stays; a failure (no AI configured, provider error, conflict) stores
  nothing and the app keeps the typed text.
- **Each turn keeps its screen** (`screen_chat_turns.screen_json`): its document is rendered on
  request, so old turns show the version they made even after later changes or a publish.
- **Undo** is ADR 0036's guarded undo: only the newest AI change, only while the draft is still what
  the AI saved, and not after a publish. The snapshot it needs is stored with the turn.
- **Lessons** ([ADR 0050](decisions/0050-ai-lessons-approved-by-people.md)): a turn that saves a
  screen right after a refused one asks the model for one rule about the error (signature
  `<type>.<field>` from the validator path); pending until the chat's author taps Remember (or an
  editor approves it in Agents → AI lessons). Approved ones (≤ 20, least used replaced) are in every screen prompt.
- **Navigate targets** ([ADR 0051](decisions/0051-ai-creates-empty-navigate-targets.md)): the prompt
  lists the app's screens; an answer may add `"newScreens"`, created as empty unpublished drafts
  after the change is saved (event `created_screen:<id>` in the chat; undo removes them while
  untouched). New links to unknown screens are refused.
- **Suggestions**: the model may add `"suggestions"` to its JSON; the server keeps ≤ 3, each ≤ 60
  characters (`screenSuggestions`).
- Tokens never appear in answers, logs (`CallLogging` logs method, path and status only) or the
  database (checked in `MobileApiTest`).
