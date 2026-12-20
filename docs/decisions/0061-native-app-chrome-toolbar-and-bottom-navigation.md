# 0061 — Native app chrome from the server: a toolbar per screen, one bottom navigation per app

- Status: Accepted (2026-12-20, owner: T-086)
- Date: 2026-12-20
- Builds on: [0035](0035-android-sdk-public-api.md) (SDK public API, Material 3-free; R13 refined
  here), [0042](0042-mixed-apps-host-variables-and-events.md) (native ↔ screen bridge),
  [0016](0016-admin-storage-sqlite.md) (settings in the admin database)

## Context

The owner wants the address book (and apps like it) to have a **bottom navigation bar and a top app
bar (toolbar) driven by the server**, with one hard rule: **they are not part of the Remote Compose
document** (owner, 2026-12-19). They must look and behave like the app's own bars: system insets,
ripples, accessibility, Material motion. The back stack and the selected tab stay as they are while
the screens below them change.

What already existed:

- The screen title travels next to the document (`X-Composecast-Screen-Title`), the home screen in
  `/brand`. Apps draw their own `TopAppBar` from the title (`ComposeCastUiState.Ready`).
- `ComposeCastNavigator` is one back stack; `ComposeCastFlow` plays it.
- `sdk-android` stays free of Material 3 (ADR 0035, rule R13), so host apps keep their design system.

## Decision (owner 2026-12-19: one bottom navigation for the whole app, icons from a catalog)

1. **Data, not UI.** The server describes the chrome; the app draws it with its own toolkit
   (Material 3, Material 2 or custom). Nothing of it is in the RC document.
2. **Toolbar: per screen**, `ScreenDefinition.toolbar` (`navigation`: `auto|close|none`, up to 3
   icon `actions` with an `Action` each, `hidden`), and `bottomBar: false` to hide the bottom bar on
   that screen (nullable: unset = shown, like every flag of the format). The title stays the screen's
   `title`. Toolbar actions may bind `{{params.*}}` and data sources (bound with the screen); actions
   that only work inside the document (`toggle`/`show`/`hide`, an event `value`) are refused.
3. **On the wire** the chrome is `ScreenChrome` JSON in the response header
   **`X-Composecast-Screen-Chrome`** (percent-encoded, like the title), sent only when it differs from
   the default. No extra request; the **ETag hashes it**, so a toolbar-only change is not a 304 and a
   304 reuses the cached chrome. A header the app cannot read means the default chrome.
4. **Bottom navigation: one per app**, `NavigationConfig` (2–5 `items`: `id`, `label`, `icon`,
   `screen`, `params`; none = no bar), served by **`GET /navigation`** (`no-cache`). It belongs to
   the `ScreenRegistry`, so it is built and swapped with the screens: every item must open a screen of
   the registry, which also refuses removing a screen the navigation uses. Files mode:
   `<data dir>/navigation.json`; admin mode: setting `navigation`, edited at **Admin → Navigation**
   (editors and admins, published at once like the home screen) and by MCP (`get_navigation`,
   `set_navigation`).
5. **Icons from a fixed catalog** (`ChromeIcons.NAMES`, snake case, 42 names). The SDK maps them to
   bundled vectors (`ComposeCastIcons`, from `material-icons-core`): nothing downloaded, works offline.
   An app older than a name shows its label only. **R13 refined:** `sdk-android` may depend on
   `material-icons-core` (vectors only, no components, no theme) and import
   `androidx.compose.material.icons.*`; Material 3 and other Material imports stay forbidden.
6. **SDK building blocks, no ready-made Material scaffold:** `ScreenDocument.chrome`,
   `ComposeCastClient.getNavigation()` (404 from an older server = no items),
   `ComposeCastTabs` / `rememberComposeCastTabs(client, fallbackScreen)` (one saved back stack per tab,
   reselect = back to the tab's root, `backToFirstTab()`; no items = one implicit tab with the fallback
   screen) and `ComposeCastNavigator.perform(action, onOpenUrl)` (the flow's handling of an action,
   for toolbar clicks). The app writes its `Scaffold`; the SDK guide shows it in about 40 lines.

## Consequences

- Toolbars and bars look native and survive screen changes; RC documents stay as they were.
- A newer server's chrome fields or icons degrade gracefully on older apps; an older server simply
  has no `/navigation` and no chrome header.
- Navigation changes reach apps when they load `/navigation` again (next start); there is no push.
- `app-shell` (no-code apps and the Preview app, T-087) draws the chrome too: the screen's actions,
  then the shell's icons (a ⋮ menu when the screen has actions); a hidden toolbar keeps the Preview
  app's controls behind a floating ⋮ button and turns the status bar icons dark on light screens.
- The admin phone preview (T-088) draws the chrome in HTML around the rendered PNG, which stays
  the RC document alone: `phone-chrome.json` (draft else live; back arrow unless the screen is a
  tab's first screen or, without tabs, the home screen) with the SDK's own vectors as SVG paths
  (`chrome-icons.json`, checked by sdk-android's `ChromeIconsSvgTest`).
- The interactive (Wasm) preview and the screens list's thumbnails draw the same bars; the Wasm
  player gets the phone's height minus them.
- Not yet:
  per-screen overflow menus; badges on tabs; a navigation rail for tablets.

## How to verify it still holds

`./gradlew :protocol:test --tests '*ChromeTest'` (format, validation, JSON),
`./gradlew :sdk-server:test --tests '*ChromeRegistryTest'` (document unchanged, ETag, binding,
navigation check), `./gradlew :server-app:test --tests '*RoutingTest' --tests '*AdminScreensTest'`
(header, `/navigation`, files and admin mode), `./gradlew :sdk-android:testDebugUnitTest --tests
'*ComposeCastChromeTest'` (client, icons = catalog, tabs), `./scripts/check-architecture.sh` (R13).
