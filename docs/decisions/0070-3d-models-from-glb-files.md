# 0070 — 3D models from `.glb` files, read on the server

- Status: Accepted (2026-12-23; the owner asked for 3D models, the details were chosen while implementing)
- Date: 2026-12-23
- Builds on: [0001](0001-remote-compose-wire-format.md), [0003](0003-embed-images-server-side.md),
  [0056](0056-text-input-and-rc-version-gate.md)

## Context

Screens should show 3D models. Since alpha25 Remote Compose draws triangle meshes with a camera, lights and textures,
but it has no model format: something has to turn a file into meshes. The Android player draws them on the CPU, in
every frame that repaints the document. Everything verified and measured:
[remote-compose.md, "3D scenes"](../remote-compose.md#3d-scenes-verified-alpha26-2026-12-23-t-105).

## Decision

1. **One component, `model3d`**: `url`, `alt`, `rotation`, `dragToRotate`. The whole model is always in view, whatever
   its size and units. There are no camera, light or material settings until a real screen needs them.
2. **Only `.glb`** (binary glTF 2.0): one file with its textures inside, which every common 3D tool exports.
3. **The server reads the file** (`sdk-server`, package `glb/`) and writes triangles and textures into the document.
   The app needs no 3D library and downloads no file. The reader is our own: `jgltf` would bring Jackson, and applying
   transforms and skins and cutting up repeating textures for this player would be our work with it too.
4. **Limits**: 20 MB per file (5 MB in the media library), 50,000 triangles, a warning in the server log above 20,000,
   textures of at most 1024 px within the document's 18 MB of bitmaps. A file that cannot be shown leaves its `alt`
   text on the screen and the reason in the log; MCP `add_media` refuses it with the reason.
5. **A model turns around its vertical axis only.** A drag also reaches the scrolling page, so vertical drags belong
   to the page.
6. **The web player draws it too** (`/play`, the panel's interactive preview), so documents avoid what it refuses:
   meshes are defined in the canvas that draws them, a drag stops at notches one pixel apart, a lit scene has no
   ambient light.

## Consequences

- An app with a player older than alpha25 gets `426` for a screen with a model (ADR 0056).
- A model makes the document heavy: 20,000 textured triangles are about 680 KB, 300 KB with gzip (T-102).
- Animations, morph targets, vertex colors and emissive, normal and metallic maps are not shown. Draco, meshopt, KTX2
  and WebP are refused.
- A model that turns by itself drops to about 8 frames a second after 3 seconds: the player limits every endless
  animation.
- The iOS sample cannot open a screen with a model, because its player has no switch for 3D.

## How to verify it still holds

`GlbReaderTest` and `Model3dRenderTest` (server), `Model3dTest` and `model3d.png` (the real player). After an
rc-players upgrade open `/play?screen=model3d` and drag the fox.
