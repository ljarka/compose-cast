# Phone authoring API (`/admin/api/mobile`)

The JSON API behind the Preview app's authoring chat (T-079,
[ADR 0047](decisions/0047-a2ui-only-for-the-authoring-chat.md)). Code: `server-admin`
(`MobileApi.kt`, `MobileChat.kt`, `ChatA2ui.kt`, `ScreenAiTurn.kt`); history: `server-store`
(`ScreenChatStore`, table `screen_chat_turns`). Tests: `MobileApiTest`, `ScreenChatStoreTest`.
Mounted only in admin mode, and only when `server-app` passes a `ScreenChatStore` (it always does).

## Endpoints

All bodies are JSON. Every route except `login` and `logout` needs `Authorization: Bearer <token>`.

| Endpoint | Body | Answer |
|---|---|---|
| `POST /admin/api/mobile/login` | `{email, password}` | `{token, email, role, expiresAt}` |
| `POST /admin/api/mobile/logout` | – (the bearer header) | 204; the token is revoked, the user's previews stop |
| `GET /admin/api/mobile/screens` | – | `{screens: [{id, title, status, home}]}` in the panel's order; `status` = `published` \| `draft` \| `unpublished` |
| `POST /admin/api/mobile/screens` | `{id, title?}` | 201 + one screen entry (an empty unpublished draft) |
| `GET /admin/api/mobile/screens/{id}/chat` | – | chat state (below) |
| `POST /admin/api/mobile/screens/{id}/chat` | `{message}` (≤ 4000 chars) | chat state after one AI turn |
| `POST /admin/api/mobile/screens/{id}/undo` | – | chat state after undoing the newest AI change |
| `POST /admin/api/mobile/screens/{id}/publish` | – | chat state after publishing the draft |

**Chat state** = the whole conversation of the signed-in user about the screen, so the app just
re-renders it after every call:

```json
{"screenId": "events", "title": "Events", "status": "unpublished",
 "previewId": "__preview-…", "previewError": null,
 "turns": [
   {"id": 1, "role": "user",  "text": "Make an events screen", "problems": [], "undone": false, "createdAt": "…", "a2ui": []},
   {"id": 2, "role": "agent", "text": "Here you go.", "problems": [], "undone": false, "createdAt": "…", "a2ui": [ …A2UI v0.9 messages… ]},
   {"id": 3, "role": "event", "text": "Published: apps get this version from their next request.", …}
 ]}
```

- `previewId`: a draft preview (ADR 0027, one per user and screen, ADR 0030) of the draft, else the
  live version; the app shows it with `ComposeCastScreen`. Null with `previewError` when it cannot render.
- `text` of an agent turn is the model's prose without its fenced JSON (like `screen-ai.js`).
- `problems`: the model's answer was not a valid screen; nothing was saved.

**Errors**: `{"error": "<message for people>", "code": "<for the app>"}`. Codes: `https_required`
(400), `rate_limited` (429), `wrong_credentials` (401), `needs_editor` (403), `unauthorized` (401,
sign in again), `not_found`, `exists` (409), `invalid_id` (422), `empty` / `too_long` (400),
`ai_not_configured` (400), `ai_failed` (502), `conflict` (409, the screen changed meanwhile),
`nothing_to_undo` / `nothing_to_publish` (409), `publish_failed` / `invalid` (422).

## A2UI controls (what the app answers)

Built by the server (`ChatA2ui`), never by the model: deterministic and tested. Format facts in
[a2ui.md](a2ui.md). One surface per agent turn, id `turn-<turn id>`, rebuilt on every answer:

| Button | Shown | Event (`action.event`) | The app does |
|---|---|---|---|
| Suggestion (≤ 3) | on the last agent turn | `suggest`, context `{text}` | sends `text` as the next message |
| Undo | on the turn whose change is still the draft | `undo` | `POST …/undo` |
| Publish (primary, in a card "Publish “id” to every app?") | same, while there is a draft | `publish`, context `{screenId}` | `POST …/publish` |

The card is the confirmation: the user's tap on Publish is the explicit act (ADR 0036: the AI never publishes).

## Rules and why

- **Token = the panel's session.** The same random 256-bit token and `sessions` row as the cookie
  (only its SHA-256 stored), 7-day TTL, revoked by logout. No second auth system to secure.
- **Same login rules as `/admin/login`:** timing-safe, one message for a wrong email or password, the
  same `LoginRateLimiter` instance (failures in the panel and the app add up).
- **Same transport rule, for login and every bearer call:** HTTPS (or `X-Forwarded-Proto: https`),
  loopback, or `COMPOSECAST_ADMIN_ALLOW_HTTP=true`. Otherwise `https_required`: over plain HTTP the
  password and the token travel unencrypted (owner, 2026-12-12).
- **Viewers are refused at login** (403 `needs_editor`, the session is revoked at once): chat, undo
  and publish are for editors and admins only (owner, 2026-12-12) and a viewer token would allow
  nothing useful. Bearer routes still apply the panel's role policy (mutating = editor) in case a
  role is lowered while a token is valid; `MobileApiTest` walks every route like `AdminPanelTest`.
- **History on the server** (owner, 2026-12-12): one conversation per screen and user, so it survives
  a reinstall and another phone; the app sends only the new message. The model gets the stored turns
  without events and without undone exchanges, the newest 20 (`MAX_CHAT_HISTORY`). Deleting a screen
  or a user deletes its turns.
- **Invalid answers stay, failures don't:** an answer with `problems` is stored (the model can fix it
  next turn, like the editor chat); a failure (no AI configured, provider error, conflict) stores
  nothing and the app keeps the typed text.
- **Undo** is ADR 0036's guarded undo: only the newest AI change, only while the draft is still what
  the AI saved, and not after a publish. The snapshot it needs is stored with the turn.
- **Suggestions**: the model may add `"suggestions"` to its JSON; the server keeps ≤ 3, each ≤ 60
  characters (`screenSuggestions`).
- Tokens never appear in answers, logs (`CallLogging` logs method, path and status only) or the
  database (checked in `MobileApiTest`).
