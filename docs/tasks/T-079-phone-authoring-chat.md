# T-079 — Create and publish screens from the phone: AI chat in the Preview app (A2UI for the chat)

Status: in progress (step 1 spike go, step 2 server API done; next: step 3 `app-authoring`) · Roadmap: showcase (ADR 0040) · Depends on: T-062 (done), T-045 B1/B2 (done) · Module: server-admin, server-store, app-shell, new `app-authoring`, gradle-plugins, docs

## Goal

The compose-cast Preview app (`app-preview`) gets a **chat button in the top app bar**. It opens a
chat screen. The user signs in there with the **e-mail and password of an admin account** on the
server already chosen in the app (connect screen, T-045). Then they talk to the AI agent the
server already has (T-062): "make a screen with upcoming events", "make the header darker". After
every turn the generated **draft** shows in the app as a real Remote Compose document. When the
user likes it, they press **Publish** and the screen is live for every app.

Owner's idea, 2026-12-12: "a chat button in the app bar, I sign in to the server from the settings
with login and password, I chat, I can create screens from the phone and publish them."

## Why

- It is the shortest demo of what compose-cast is: describe a screen, see it natively, publish,
  with no admin panel and no app release (ADR 0040, showcase).
- It shows both Google approaches side by side, each where it fits: **A2UI** for the agent
  conversation UI and **Remote Compose** for the published screens ([ADR 0047](../decisions/0047-a2ui-only-for-the-authoring-chat.md)).
- Almost everything exists already: AI screen authoring with validation and draft-only saves
  (ADR 0036), drafts and publishing, roles, draft preview ids `__preview-…` (ADR 0027).

## Design

### Flow

1. Preview app → app bar → chat icon (only with `app.preview=true`, never in branded apps).
2. Not signed in → login form (e-mail, password) for the connected server. Same accounts, roles and
   HTTPS rule as `/admin/login` (`COMPOSECAST_ADMIN_ALLOW_HTTP` for local http).
3. Pick a screen (list) or "New screen" (id + title).
4. Chat. Each turn: server runs the T-062 screen AI → validates → saves a **draft** → creates a
   draft preview id → replies with text + preview id + A2UI messages. The app shows the draft
   above/next to the chat via the normal `ComposeCastScreen` with the preview id.
5. Controls in the chat are an **A2UI surface**: suggestion chips ("darker header", "add a
   filter"), "Undo last change", and a confirm card "Publish `events`?" [Publish] [Keep editing].
6. Publish = an explicit user tap → `POST …/publish` (role editor or admin). The agent never
   publishes on its own (ADR 0036 stays: AI saves only drafts).

### Server (`server-admin`): a small JSON API next to the HTML panel

The panel is cookie + HTML form based; the phone needs JSON with a bearer token:

| Endpoint | Purpose |
|---|---|
| `POST /admin/api/mobile/login` | `{email, password}` → `{token, role, expiresAt}`; same `AdminAuth.login`, same `sessions` table, same timing-safe errors and rate limit |
| `POST /admin/api/mobile/logout` | revokes the token |
| `GET /admin/api/mobile/screens` | ids, titles, draft/live state |
| `POST /admin/api/mobile/screens` | create an empty screen (id, title) |
| `GET /admin/api/mobile/screens/{id}/chat` | the stored conversation for this screen (turns with their A2UI messages), to resume on any device |
| `POST /admin/api/mobile/screens/{id}/chat` | one AI turn (reuses `ScreenAiPages` logic, no HTML) → `{reply, previewId, problems, a2ui: [...]}` |
| `POST /admin/api/mobile/screens/{id}/undo` | the ADR 0036 guarded undo |
| `POST /admin/api/mobile/screens/{id}/publish` | publish the current draft |

- `Authorization: Bearer <token>`; chat, undo, create and publish need role editor or admin.
- **A2UI messages are built by the server, not by the model.** The model keeps returning the
  ADR 0036 JSON plus an optional `suggestions: [string]`; the server turns suggestions, undo and
  the publish confirm into A2UI component messages from a tiny fixed catalog. Deterministic,
  testable, no hallucinated UI.
- Chat history: **stored on the server** (owner 2026-12-12), new `server-store` table
  `screen_chat_turns` (screen id, user id, role user/agent, text, preview id, A2UI JSON, created at).
  One conversation per screen and user; the server sends the model the stored turns, so the phone
  sends only the new message. Survives reinstall and another phone; deleting a screen deletes its turns.

### Android

- New module **`app-authoring`** (Android library): login, screen list, chat screen, token storage
  (per server URL, encrypted), A2UI rendering with `androidx.a2ui` + `material3-a2ui`.
- The `io.composecast.app` plugin adds it **only when `app.preview=true`**. `sdk-android` and
  `app-shell` get no A2UI dependency; `app-shell` exposes an optional "app bar action" hook that the
  plugin fills for preview builds.
- Draft preview = existing `ComposeCastScreen` + preview id. No new renderer for screens.

## Steps

1. **Spike (time-box ½ day):** read the `androidx.a2ui` sources jar (current alpha). Record in a new
   `docs/a2ui.md`: message format, catalog API, actions, `compileSdk`/`minSdk`, size. Decide whether
   `material3-a2ui`'s basic catalog is enough for chips/buttons/cards. Go/no-go recorded here.
2. ✅ (2026-12-12) Server mobile API + tests (`MobileApiTest`: login/limit/roles/chat with a fake AI provider/
   publish/undo; `SecretLeakTest`-style check that tokens never appear in logs).
3. `app-authoring` module + plugin wiring + `app-shell` app-bar hook; check that a branded build
   (`app-template`) has **no** A2UI classes (dex check in `verify-app-repository.sh`).
4. Maestro flow `app-preview/maestro/authoring.yaml`: login → new screen → one prompt (fake AI on
   the test server) → draft visible → Publish → screen live.
5. Docs: `app-authoring/AGENTS.md`, `server-admin/AGENTS.md`, preview playbook, feature
   checklist, history, README screenshot of the chat.

## Acceptance criteria

- In the Preview app connected to a server with AI configured, an editor signs in, creates a
  screen by chatting, sees the draft rendered natively, and publishes it; `app-template` then shows it.
- A viewer cannot chat, undo or publish; a wrong password never says which part was wrong.
- AI never publishes; every publish is a user tap.
- Branded apps contain no chat button and no A2UI code.
- `./scripts/verify.sh` green; Maestro flow passes on the emulator.

## Owner answers (2026-12-12)

1. Priority: **before** the RC catalog track (T-018 paused after its step 1).
2. The app is the **Preview app** (`app-preview`) only; not `app-template`.
3. Chat, undo and publish: **editors and admins only**. A viewer signing in sees a "needs the
   editor role" message (the login endpoint may still reject viewers outright — implementer's choice,
   record it under Decisions).
4. Plain http login only with `COMPOSECAST_ADMIN_ALLOW_HTTP=true`, exactly like the panel: otherwise
   the app shows "this server needs HTTPS to sign in". Reason: over http the password and the token
   travel unencrypted and anyone on the same network can take over the account.

## Decisions

- Screens never travel as A2UI; A2UI is only the chat controls (ADR 0047). Reason: one wire format
  for screens (ADR 0001), WYSIWYG draft preview, iOS preview keeps working (ADR 0041).
- Server builds the A2UI messages, the model doesn't (deterministic, testable). Alternative: let the
  model emit A2UI — rejected for now, can be tried later behind the same API.
- **Spike (step 1) go/no-go: go** (2026-12-12, A2UI `1.0.0-alpha03`, facts in [a2ui.md](../a2ui.md)).
  The basic catalog (`material3-a2ui`) covers chips, cards and buttons; no custom components.
  Cost: `material3-a2ui` pulls Compose 1.13 alpha + Material3 1.5 alpha into the app that includes
  it, so only the Preview app gets it and the Preview app's RC screens are re-checked on the
  emulator (Maestro) in step 3. Server writes the v0.9 JSON itself (AAR-only artifacts).

## Owner answers, round 2 (2026-12-12)

5. Compose alpha from `material3-a2ui` in the Preview app: accepted (owner did not see a problem).
   The risk is only that the Preview app plays RC screens on a newer Compose than branded apps;
   step 3 re-checks the RC screens in the Preview app on the emulator.
6. **The conversation itself shows UI.** It is a message list; every agent message is text plus an
   inline A2UI surface (cards, chips, buttons). The draft appears **inline in the conversation** as a
   card holding the RC preview (`ComposeCastScreen` with the preview id), tap → full screen. No fixed
   split between preview and chat. The RC card is our own composable placed in the message list next
   to the A2UI surface (screens still never travel as A2UI, ADR 0047).
7. Chat history **on the server** (see Design → Server).
- **Step 2 (server API) as built:** viewers are refused at login (403 `needs_editor`, no token).
  Every chat endpoint answers with the whole conversation (turns + A2UI + `previewId`), so the app
  just re-renders it. A2UI event names for step 3: `suggest` (context `text` → send as the next
  message), `undo` → `POST …/undo`, `publish` (context `screenId`) → `POST …/publish`. The publish
  confirm is the card itself (text "Publish “id” to every app?" + the Publish button), no second dialog.
  Invalid model answers stay in the conversation with their `problems`; failures store nothing (the
  app keeps the typed text). Details: [mobile-api.md](../mobile-api.md).

## Next: step 3 (`app-authoring`), how to start

- New Android library module `app-authoring` (`AGENTS.md`, ADR 0023): Retrofit-free `HttpURLConnection`
  or Ktor client like `sdk-android` does (check which it uses), kotlinx-serialization for the API JSON.
- Token per server URL in encrypted storage; `Authorization: Bearer`; on 401 back to the login form;
  on `https_required` show the server's message.
- Chat screen = `LazyColumn` of turns: user bubble, agent bubble (`text`, `problems`), then
  `A2uiSurface` for the turn's `a2ui` (one `A2uiMessageProcessor`, feed each message with
  `processInput`), then for the newest applied turn a card with `ComposeCastScreen(previewId)` (tap →
  full screen). Route `outboundEvents` by event name (above).
- Plugin wiring only for `app.preview=true`; dex check that `app-template` has no `androidx.a2ui`.

