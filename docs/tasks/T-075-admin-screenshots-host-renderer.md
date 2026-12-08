# T-075 — Admin screenshots with the preview renderer on the host (re-record `data-binding.png`)

Status: later · Roadmap: quality (split from T-074) · Depends on: — · Module: preview-renderer (script only), docs

## Goal

`./scripts/admin-screenshots.sh` works reliably on Apple silicon, so every README admin screenshot
can be re-recorded; first use: re-record `docs/images/admin/data-binding.png` (the last T-074
screenshot still in the old look).

## Why

The script runs the linux/amd64 `preview-renderer` image, emulated on Apple silicon; it hangs on
the `data` screen's `phone.png` (external API fetch; egress verified OK, T-074). A native
linux/arm64 image is **not possible** today: Robolectric's `nativeruntime-dist-compat` 1.0.19 has
no linux/arm64 build ([ADR 0032](../decisions/0032-phone-preview-rendered-by-robolectric.md)). The
renderer does run natively on macOS (warm render 56–71 ms, ADR 0032).

## Design

- `admin-screenshots.sh --host-renderer` (default on Darwin/arm64): `./gradlew :preview-renderer:installRenderer`,
  start `preview-renderer/build/renderer/bin/preview-renderer` with `PORT=$RENDERER_PORT`, same
  health wait and cleanup as the container. Docker stays the default elsewhere (CI, Linux amd64).
- Re-check the ADR 0032 note on arm64 when Robolectric updates the native runtime.

## Steps (files to touch)

1. `scripts/admin-screenshots.sh`: host-renderer mode (start, health wait, kill on exit).
2. Run it; look at every PNG; commit `data-binding.png` (and any other changed image).

## Acceptance criteria

- On an Apple-silicon Mac the script finishes without hangs and writes all admin PNGs.
- `data-binding.png` shows the granat + piasek look (ADR 0043).

## Verification

`./scripts/admin-screenshots.sh` (look at the PNGs), `./scripts/verify.sh`.

## Docs to update

`preview-renderer/AGENTS.md` (host mode), `docs/history.md`.

## Out of scope

A linux/arm64 renderer image (blocked upstream, see Why).
