# T-106 — `carousel`: pages that come to rest under the finger

Status: done · Roadmap: S8 (part of T-022, owner request) · Depends on: T-014 ·
Module: protocol, sdk-server, server-admin, server-app, compat-tests

## Goal

A screen shows pages that the user swipes sideways and that always stop exactly on a page.

## Design

```json
{ "type": "carousel", "pageFraction": 0.85, "spacing": 12, "children": [ { "type": "card", "children": [] } ] }
```

`sdk-server` `render/Carousel.kt` writes the pages, the scroll and the dots. Decision and limits:
[ADR 0071](../decisions/0071-carousel-that-rests-on-pages.md). What the players do:
[remote-compose.md](../remote-compose.md), behavior 42. Format: [screen-json-format.md](../screen-json-format.md).

## Done when

- One swipe, however fast, moves one page; a short slow drag goes back; a page caught on its way still rests on a page.
- The page around the carousel scrolls up and down, and other carousels and galleries stay where they are.
- Pages with long texts are as high as they need, and the carousel no higher.
- The demo screen `carousel` works on the real player and opens in `/play` (free scroll there).

## Not done

- **Not yet tried on a phone or emulator**: built where no emulator runs, tested with the real player under
  Robolectric. Try the demo screen `carousel` (`app-template/maestro/showcase.yaml` has the steps).
- Automatic paging, an endless loop, a value with the current page: no screen needs them yet.
