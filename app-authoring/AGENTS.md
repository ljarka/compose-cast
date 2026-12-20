# app-authoring — AGENTS.md

The Preview app's **authoring chat** (T-079, [ADR 0047](../docs/decisions/0047-a2ui-only-for-the-authoring-chat.md),
[ADR 0048](../docs/decisions/0048-agent-turns-as-a2ui-surfaces.md)): sign in to the connected
server with an admin account, chat with its screen AI, see every version of the screen in the
history as a real Remote Compose document, publish by a tap. The only module that uses **A2UI**.
Server side: [docs/mobile-api.md](../docs/mobile-api.md). A2UI facts: [docs/a2ui.md](../docs/a2ui.md).

## How it gets into an app

The `io.composecast.app` plugin adds this library **only when `app.preview=true`** (and then sets
`compileSdkMinor = 1`, see below). It declares itself to app-shell in its manifest
(`<meta-data android:name="io.composecast.shell.EXTENSION" android:value="…AuthoringExtension"/>`);
the shell exposes it as an action (`Create with AI`) in the Preview app's sticky notification
([app-shell](../app-shell/AGENTS.md), `ShellExtension`, ADR 0064).
Branded apps never contain it: `scripts/verify-app-repository.sh` fails if their dex has
`androidx/a2ui` or `io/composecast/authoring` classes.

## Files

| File | Purpose |
|---|---|
| `AuthoringExtension.kt` | `ShellExtension` (icon, label, `shortLabel = "Create with AI"`, sticky notification hooks via `PreviewControlsNotification`, `CreateAppContent` → `CreateAppScreen`, `Content(serverRootUrl, appSlug, client, onClose)` → `AuthoringScreen`); public no-arg constructor, kept by `consumer-rules.pro` |
| `CreateAppScreen.kt` | Full-screen "Create app" flow opened from Preview Settings (above the app list) or an empty server: shares `TokenStore` login, checks admin role + templates via `GET /me`, creates via `POST /admin/api/mobile/apps`, switches Preview to the new app; `suggestAppSlug` |
| `PreviewControlsNotification.kt` | ADR 0064: posts/cancels the Preview app's ongoing silent notification (`Refresh`, `Create with AI`, `Settings`) using `POST_NOTIFICATIONS` declared in this module's manifest (so branded apps never include notification permission or posting bytecode) |
| `AuthoringScreen.kt` | Login form (at `serverRootUrl`, session shared across apps) → screen list (+ "New screen" dialog when `canEditApp`, else read-only banner; empty unpublished `isNew` screens pinned at top with a "New" badge) → chat; top bar title + subtitle (`screenId · status`), the rounded message field with the send button inside, `FullPreview` (a turn's document or the current draft on the whole screen); `statusText` |
| `ChatTranscript.kt` | The conversation like a coding-agent chat (owner: "like opencode"): user messages (and in-flight `PendingUserMessage` with its image) in quiet bubbles on the right with a copy icon button, each agent turn full width as its **A2UI surface** with a quiet "Copy" text button below for the turn's prose (`LocalClipboardManager`), publish notes, "Working…"; `TurnPreview` (fetches a turn's RC bytes, `ScreenDocument.fromBytes`, `ComposeCastScreen`), `PreviewFrame` (rounded outlined frame + "Open"), `PreviewTarget` |
| `ChatControls.kt` | The chat catalog `urn:composecast:a2ui:chat:v1` = Material basic catalog components/functions + `ScreenPreviewComponent` (`A2uiComponent`, property `turn`); `rememberChatSurfaces`: a fresh `A2uiMessageProcessor` per chat state fed every turn's messages, events → `ChatEvent` |
| `AuthoringController.kt` | State without views (`mutableStateOf`): session (keyed by `serverRootUrl`), screens, `canEditApp`, `appName`, chat, busy, error, unsent text, attachment, in-flight `pending` (`PendingMessage`, restored to input on failure); login/logout/open/create/send/undo/publish; `ChatEvent.of(name, context)` (`suggest`/`answer`/`undo`/`publish`/`lesson_approve`/`lesson_dismiss`, unknown → ignored); turn documents & sent images cached per screen; 401 `unauthorized` → back to the login form |
| `AuthoringApi.kt` | Ktor (OkHttp) client of `/admin/api/mobile` (login/logout at server root; screens/chat/brand under `/apps/{slug}/…` when `appSlug != null`, else default app) with `Authorization: Bearer`; DTOs (`LoginResult`, `AppAccess`, `ScreenEntry`, `ScreensResponse`, `ChatState`, `Turn`); errors → `AuthoringException(status, code, message)`, unreachable = `network`; 180 s request + socket timeout |
| `BrandColorsScreen.kt` | Light and dark brand colors editor (live preview, swatches, defaults; admins save, editors view) |
| `ChatImage.kt` | T-083 ([ADR 0052](../docs/decisions/0052-inspiration-images-in-the-phone-chat.md)): an inspiration image to send; `loadChatImage` shrinks a picked photo to 1280 px (JPEG 85, PNG with transparency; `ImageDecoder` applies EXIF rotation); the picker button, thumbnail and the image above the user's bubble live in `AuthoringScreen`/`ChatTranscript` |
| `TokenStore.kt` | `SessionStore` per server URL (SHA-256 key) in SharedPreferences; the token AES-GCM-encrypted with an Android Keystore key (`security-crypto` is deprecated) |
| `res/drawable/ic_*.xml` | Icons: chat (app bar), send, back, sign out, add, overflow menu, add photo, close, copy |

## Decisions

- **The app draws little; the server's A2UI draws the agent** (ADR 0048): text, problems, the
  `ScreenPreview`, suggestions and the Undo/Publish card all come in a turn's surface. Native here:
  user messages, publish notes, input, bar, login and list.
- **Every turn its own version**, never a picture: `ScreenPreview` plays the turn's RC document from
  `…/turns/{turn}/document`. Before any agent turn the chat shows the screen as it is now
  (`previewId` + `ComposeCastView`).
- **Fresh A2UI processor per chat state:** every answer is the whole conversation, and A2UI throws on
  a second `createSurface` with the same id (alpha03). Cheap; keeps the app stateless.
- The list scrolls to its very end (`SCROLL_TO_END` offset) on every new state **and** when the
  surfaces arrive (they are processed after the first frame and the item grows): otherwise the
  controls stay below the fold (seen on the emulator).
- The password is never put into saved instance state; the session survives restarts (token store).
- **`compileSdkMinor = 1`:** the A2UI AARs need Android 37.1 APIs (`checkAarMetadata`). The plugin sets
  it for `app.preview=true` only; platform `android-37.1` must be installed.
- **Compose alpha:** `material3-a2ui` resolves Compose 1.13 alpha + Material3 1.5 alpha for the whole
  Preview app (accepted by the owner); RC screens are re-checked there on the emulator.

## Tests

```bash
./gradlew :app-authoring:testDebugUnitTest      # AuthoringControllerTest: API + state against a MockEngine
# On the emulator (server in admin mode with an AI provider, COMPOSECAST_ADMIN_ALLOW_HTTP=true):
maestro test -e SERVER=http://10.0.2.2:8095 -e EMAIL=… -e PASSWORD=… -e SCREEN=<new id> \
  -e REPLY="<first AI reply text>" -e DARKER="<reply to 'Darker header'>" app-preview/maestro/authoring.yaml
# T-080: refused answer → Fix errors → lesson card → Remember (fake AI: see the flow's header)
maestro test -e SERVER=… -e EMAIL=… -e PASSWORD=… -e SCREEN=<new id> -e LESSON="<lesson text>" \
  app-preview/maestro/lessons.yaml
# T-082: "opens another screen" → target question → New empty screen (fake AI: the flow's header)
maestro test -e SERVER=… -e EMAIL=… -e PASSWORD=… -e SCREEN=<new id> app-preview/maestro/navigation.yaml
# T-083: photo picker → thumbnail → Send → image above the bubble (photo push + fake AI: the header)
maestro test -e SERVER=… -e EMAIL=… -e PASSWORD=… -e SCREEN=<new id> -e REPLY="<prose>" app-preview/maestro/image.yaml
```

A fake AI provider is enough for the flow (it checks the app, not the model): any HTTP server that
answers Ollama's `POST /api/chat` with `{"message":{"content":"<prose>\n```json\n{title, suggestions, components}\n```"}}`,
configured in the admin panel → Agents (or `app_settings`: `ai.provider=ollama`, `ai.baseUrl`, `ai.model`).
