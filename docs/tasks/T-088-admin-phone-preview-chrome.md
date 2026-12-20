# T-088 — The admin phone preview draws the toolbar and bottom navigation

Status: done · ADR [0061](../decisions/0061-native-app-chrome-toolbar-and-bottom-navigation.md) ·
Roadmap: I2 follow-up (owner 2026-12-20) · Depends on: T-086, T-087 · Module: server-admin, sdk-android (test), docs

## Goal (owner)

"Dodaj toolbar i nawigację do podglądu telefonu w panelu admina" (2026-12-20).

## Done

- `PhoneChrome.kt`: `phoneChrome(screen, navigation, homeScreen)` → toolbar (hidden or title, back
  arrow / X unless the screen is a tab's first screen or the home screen without tabs, actions) and
  tabs (the previewed tab selected; none with `bottomBar: false`); `GET
  /admin/screens/{id}/phone-chrome.json` (saved draft, else live).
- `chrome-icons.json` (server-admin resources): the SDK's `ComposeCastIcons` as SVG path data,
  generated and checked by sdk-android's `ChromeIconsSvgTest` (`RECORD_CHROME_ICONS=1` rewrites it).
- `visual.ftl` + `_layout.ftl`: `#phone-topbar` and `#phone-tabs` stick to the top and bottom of the
  scrolling phone frame (light and dark); redrawn after every save with the phone image. The PNG and
  the click-to-select overlay are unchanged (the chrome is outside the RC document).

- Interactive (Wasm) preview (owner 2026-12-20: "Dodaj toolbar i nawigację do podglądu
  interaktywnego"): `#phone-interactive-topbar`/`#phone-interactive-tabs` around the player, the same
  render; the player is created with the phone's height (411×914 dp) minus the shown bars and
  restarted when a save shows or hides a bar; `data-chrome-theme` on both frames follows Light/Dark.

- Screens list thumbnails (owner 2026-12-20: "Czy podglądy ekranów na admin:screens.header też
  mogłyby mieć toolbar i bottom navigation menu?"): `.thumb-phone` = a small phone with the same bars
  (`thumbChrome`, paths only; a line instead of the title, unreadable at 90 px) around `thumb.png`,
  computed with the list (`rows`), light/dark with the thumbnail.

## Verify

`./gradlew :server-admin:test --tests '*PhoneChromeTest'`, `:server-admin:playwrightTest --tests
'*PhoneChromePlaywrightTest'`, `:sdk-android:testDebugUnitTest --tests '*ChromeIconsSvgTest'`.

## Follow-ups

- Template and component thumbnails stay bare (no app around them).
