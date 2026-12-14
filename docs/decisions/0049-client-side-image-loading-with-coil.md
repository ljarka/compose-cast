# 0049 — Client-side image loading with Coil and named bitmaps

- Status: Accepted (amends [0003](0003-embed-images-server-side.md))
- Date: 2026-12-14

## Context

[ADR 0003](0003-embed-images-server-side.md) embedded images server-side because Remote Compose's
built-in URL images (`Limits.ENABLE_IMAGE_URLS = false`, 1×1 size check, main-thread fetch) are not
usable. Embedding works for small hero screens and offline previews, but hits two real limits on
phones:

1. **20 MB per-document bitmap cap** (`Limits.MAX_BITMAP_MEMORY`, verified in RC `1.0.0-alpha25`):
   `CoreDocument.calculateBitmapMemory()` sums `width * height * 4` across every `BitmapData` in a
   document and disables `RemoteComposeView` with `"Bitmap memory …MB!"` when exceeded.
2. **Latency and payload size:** screens with several AI-generated or list images grow to megabytes
   and block `GET /screens/{id}` while the server fetches every image.

Verified in RC `1.0.0-alpha25` sources: `RemoteComposePlayer.setUserLocalBitmap(name, bitmap)`
overrides a `NamedVariable` of type `IMAGE_TYPE` named `USER:<name>` and automatically updates its
`BitmapData` dimensions (`AndroidRemoteContext.updateBitmapDataDimensions`). `bitmapMemory()` is
only checked against the `BitmapData` ops encoded in the document on `setDocument()`.

## Decision

Adopt a **hybrid, header-negotiated** image mode:

1. Clients that load images themselves send `X-Composecast-Client-Images` (`Headers.CLIENT_IMAGES`):
   - `"1"` (`ImageMode.ClientNamed`, default for `sdk-android` and `app-authoring`): `sdk-server`
     skips fetching images and emits a distinct 1×1 transparent PNG placeholder per unique URL
     named `USER:image:<url>`. `sdk-android` (`ClientImages.kt`) loads each via **Coil 3**
     (`coil` + `coil-network-okhttp`, downsampled to the device screen width, software `ARGB_8888`)
     and injects it with `player.setUserLocalBitmap(...)` + `requestLayout()` + `invalidate()`.
   - `"url"` (`ImageMode.ClientUrl`, used by `examples/ios-preview` on `yschimke/rc-players`):
     `sdk-server` resolves server-relative `/media/…` paths against the request origin
     (`X-Forwarded-Proto` + `Host`) and emits 1×1 `ENCODING_URL` bitmaps (`remoteNamedBitmapUrl`),
     which `rc-players` loads asynchronously via its built-in Coil 3 + Darwin `RcImageLoader`.
2. Callers that do not send `X-Composecast-Client-Images` — `preview-renderer` (admin panel
   phone preview), `compat-tests` goldens, and older SDK builds — continue to receive
   server-embedded images (`ImageMode.Embedded`, with the 18 MB per-document bitmap cap in `Images.kt`).

## Consequences

- Phone documents stay a few KB and open immediately; images load progressively from Coil's cache
  at screen-appropriate resolution without tripping RC's 20 MB document cap.
- `preview-renderer` stays offline, deterministic, and fast; existing screenshot goldens and older
  clients remain compatible.
- `sdk-android` adds `io.coil-kt.coil3:coil` and `io.coil-kt.coil3:coil-network-okhttp`.
- Images without explicit `height` or `aspectRatio` in client-image mode default to a 16:9 box
  (`contentWidthDp * 9/16`) so the 1×1 placeholder never collapses to 1 dp.

## How to verify it still holds

- `RemoteComposeRendererTest` (`clientImages mode emits distinct USER:image placeholders without fetching`).
- `ClientImagesTest` (`sdk-android`) and `ClientImageLoadingTest` (`compat-tests`, real
  `RemoteComposePlayer` under Robolectric).
