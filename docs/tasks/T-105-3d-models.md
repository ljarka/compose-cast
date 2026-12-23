# T-105 — `model3d`: 3D models from `.glb` files

Status: done · Roadmap: components (owner request) · Depends on: T-021 (version gate) ·
Module: protocol, sdk-server, server-admin, server-mcp, server-app, compat-tests

## Goal

A screen shows a 3D model that the user turns with a finger, drawn by the Remote Compose player.

## Design

```json
{ "type": "model3d", "url": "https://example.com/chair.glb", "alt": "Oak chair", "rotation": "{{values.turn}}" }
```

The server reads the `.glb` (`sdk-server`, package `glb/`) and writes its triangles and textures into the document
(`render/Model3d.kt`). Decision and limits: [ADR 0070](../decisions/0070-3d-models-from-glb-files.md). What the
players do with 3D, with measurements:
[remote-compose.md, "3D scenes"](../remote-compose.md#3d-scenes-verified-alpha26-2026-12-23-t-105). Format:
[screen-json-format.md](../screen-json-format.md).

## Done when

- A sideways drag, a slider and a data value turn the model; a tap runs its action; the page still scrolls.
- A file that cannot be shown leaves its `alt` text on the screen, the reason in the server log, and is refused by MCP
  `add_media`.
- The demo screen `model3d` works on the emulator, in `/play` and in both previews of the panel.

## Not done, on purpose

- Uploading files in the panel: models come by url or over MCP, like images.
- More than 10 frames a second on average for endless animations: a player setting in `sdk-android` that costs battery
  and changes every `animate` loop.
- 3D primitives, 3D particles and mesh expressions: T-022.
