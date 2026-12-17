# 0052 — Inspiration images in the phone chat, kept with their message

- Status: Accepted (extends [0047](0047-a2ui-only-for-the-authoring-chat.md), [0036](0036-ai-screen-authoring.md))
- Date: 2026-12-17

## Context

Owner, 2026-12-17: the Preview app's chat should let the user send a photo as inspiration for the
screen. The panel's screen AI already accepted an image per message (base64, PNG/JPEG/WebP ≤ 5 MB,
`AiChatMessage.imageBase64`, sent to Ollama as `images` and to OpenAI-compatible APIs as an
`image_url`), but the phone chat sent text only and its history lives on the server.

## Decision

1. `POST …/chat` takes an optional `imageBase64` + `imageMime`. The server decodes it and checks the
   **file signature** matches the type (PNG, JPEG, WebP; ≤ 5 MB); otherwise 400 `invalid_image`,
   nothing asked or saved. An image may come without text (the model then reads
   "Design this screen inspired by the attached image.").
2. The image is stored **with its user message** (`screen_chat_turns.image`/`image_mime`, schema
   v7), not in `media_assets`: it is private to the chat (served only to its author at
   `GET …/turns/{turn}/image` with the bearer token), never to apps, and goes away with the chat.
3. **Only the newest image** of the conversation goes to the model, with its message, on every turn
   (follow-ups like "closer to the photo" still see it); older images' messages carry a note
   instead. One vision input per request keeps turns affordable and fast.
4. The app picks with the **system photo picker** (`PickVisualMedia`, no storage permission) and
   shrinks the image to 1280 px on its longest side (JPEG 85, PNG when it has transparency) before
   upload. The image is drawn natively above the user's bubble (user messages are native, ADR 0048).
5. A refused send keeps the text and the image in the input.

## Consequences

- The AI provider must be vision-capable for the image to matter; a text-only model fails or
  ignores it (the Settings help says so already).
- The lesson AI (ADR 0050) never gets the image: lessons are about the protocol, not the picture.

## How to verify it still holds

`./gradlew :server-admin:test --tests '*MobileImagesTest*' :server-store:test :app-authoring:testDebugUnitTest`;
on the emulator `app-preview/maestro/image.yaml` (fake AI and photo push in its header).
