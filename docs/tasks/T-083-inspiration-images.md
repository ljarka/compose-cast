# T-083 — An inspiration photo in the phone chat

Status: done (`6e9ea43`) · Roadmap: T-079 follow-up (owner request 2026-12-17) · Module: server-store, server-admin, app-authoring

## Goal (owner)

"The chat in compose-cast Preview should let me send a photo as inspiration for the screen."
Decision: [ADR 0052](../decisions/0052-inspiration-images-in-the-phone-chat.md).

## Done

- `server-store`: `screen_chat_turns.image` + `image_mime` (schema v7); `ScreenChatStore.append(image)`,
  `image(screen, user, id)`; `turns()` reads no image bytes.
- `server-admin`: `ChatImages.kt` (`chatImage` decode + signature check, `turnImage` route);
  `ChatRequest.imageBase64/imageMime`; `modelHistory` sends only the newest image; `hasImage` per turn;
  `GET …/turns/{turn}/image`. Test: `MobileImagesTest`.
- `app-authoring`: photo picker button in the message field, thumbnail with remove, image-only
  send, `ChatImage.kt` (shrink to 1280 px), the sent image above the user's bubble
  (`AuthoringApi.image`, cached). Tests: `AuthoringControllerTest`.
- Emulator: `app-preview/maestro/image.yaml` (2026-12-17; a 1350×3000 JPEG of 219 KB arrived as a
  44 KB JPEG; screenshots looked at: thumbnail in the field, image above the bubble).

## Follow-ups

- Tap the sent image to see it full screen.
- The panel editor chat keeps its own (browser-side) image handling; nothing shared yet.
