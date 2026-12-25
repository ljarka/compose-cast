# 0071 — `carousel`: pages swiped with a finger that come to rest on a page

- Status: Accepted (2026-12-25; the owner picked the feature, the details were chosen while implementing)
- Date: 2026-12-25
- Builds on: [0001](0001-remote-compose-wire-format.md), [0015](0015-screen-model-is-the-product.md)

## Context

A `row` with `scroll` stops wherever the finger leaves it. Onboarding pages, offers and photos need a list that always
stops on a page. Remote Compose has touch expressions with notches, but its ready-made `horizontalScroll(position,
notches)` ignores the space between pages, skips pages on a quick swipe and needs up to 2 seconds to settle. What the
players really do is in [remote-compose.md, behavior 42](../remote-compose.md).

## Decision

1. **One component, `carousel`**: `children` (one page each), `pageFraction`, `spacing`, `indicator`, `color`. No
   automatic paging, no endless loop and no "current page" value until a real screen needs them.
2. **One swipe, one page.** The bounds of the finger are the neighboring pages and move with the position.
3. **`pageFraction` is 0.7 to 1.** The last page ends at the right edge; with narrower pages it would be less than half a
   page after the one before it, and the carousel would never rest on it.
4. **The server knows the number of pages.** `showIf` or `visibility` on a page and a `repeat` over a host list are
   refused, because they would leave holes in the pages and dots; inside a page they work. A `repeat` over data from
   the server is fine.
5. **Dots up to 12 pages, a bar above.** 0 or 1 page is shown without a scroll and without dots.
6. **Documents stay playable in the web player**, which refuses a whole document for a custom settling speed or an
   intrinsic width. So the finger moves a value in units of its own, and the pages are placed with `computePosition`.

## Consequences

- Works with alpha23 operations only, so no version gate.
- In `/play` and the panel's interactive preview the carousel scrolls freely: it does not stop on a page and its dots
  stand still, because that player scrolls by itself and ignores the touch expression's variable.
- The carousel is as high as its highest page.
- In a container narrower than the screen the pages get their final width a few frames after the first one.
- A slider or a sideways scroll inside a page would move together with the carousel; do not put one there.

## How to verify it still holds

`CarouselTest` (the real player: swipes, a caught page, heights, taps, live data), `CarouselRenderTest`,
`carousel.png`. After an rc-players upgrade open `/play?screen=carousel`.
