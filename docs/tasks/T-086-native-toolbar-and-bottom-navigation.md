# T-086 — Native toolbar and bottom navigation driven by the server

Status: done · ADR [0061](../decisions/0061-native-app-chrome-toolbar-and-bottom-navigation.md) ·
Roadmap: I2 follow-up (owner 2026-12-19) · Depends on: T-059 (flow + navigator), T-085 (address book) ·
Module: protocol, sdk-server, server-app, server-store, server-admin, server-mcp, sdk-android, docs

## Goal (owner)

"I'd like the Address Book to have a bottom navigation menu and a toolbar controlled from the
backend. These components must not be part of the Remote Compose document." (2026-12-19). Decisions:
one bottom navigation for the whole app; icons from a catalog.

## Done

- **protocol** (`Chrome.kt`): `Toolbar`, `ToolbarAction`, `ToolbarNavigation`, `ScreenChrome`,
  `NavigationConfig` / `NavigationItem` (+ `problems()`), `ChromeIcons` (42 names), `ChromeJson`
  (strict for authoring, lenient on the wire); `ScreenDefinition.toolbar` / `bottomBar` (+ `chrome`),
  validated with JSON paths; `Headers.SCREEN_CHROME`.
- **sdk-server**: toolbar actions bound with the screen; `RemoteScreen.chrome`, ETag includes it;
  `RegistryBuilder.navigation()` (items must open registry screens), `ScreenRegistry.navigation`;
  DSL `toolbar` / `bottomBar`.
- **server-app**: `X-Composecast-Screen-Chrome` header, `GET /navigation`, `navigation.json` in files
  mode (and the first-start import), setting `navigation` in admin mode (`publishNavigation`; deleting
  a screen the navigation uses is refused).
- **server-admin**: `/admin/navigation` (menu **Navigation**): up to 5 rows label / icon / published
  screen; editors and admins save, viewers read. The visual editor's Screen form shows `toolbar` and
  `bottomBar` (generated from the serializer).
- **server-mcp**: `get_navigation` (read) and `set_navigation` (editors, publishes at once); the
  icon catalog is listed in `get_format`'s server notes.
- **sdk-android**: `ScreenDocument.chrome`, `ComposeCastClient.getNavigation()`, `ComposeCastIcons`,
  `ComposeCastTabs` + `rememberComposeCastTabs`, `ComposeCastNavigator.perform`,
  `ComposeCastDefaults.openUrl`; `ComposeCastFlow` uses `perform`. R13 allows `material-icons-core`.
- **Address book** (`address-book-app`, `address-book-server`, outside this repo): Material 3
  `TopAppBar` + `NavigationBar` from the server; screens with `toolbar`, `navigation.json`.

## Verify

`./scripts/verify.sh` (all of the tests in ADR 0061), `./gradlew :server-admin:playwrightTest`
(`NavigationPlaywrightTest`).

## Follow-ups (not specified yet)

- Done: the Preview app and no-code apps ([T-087](T-087-shell-draws-app-chrome.md)), the admin phone
  preview ([T-088](T-088-admin-phone-preview-chrome.md)).
- Tab badges (a host variable?), overflow menu for more than 3 actions, navigation rail on tablets.
