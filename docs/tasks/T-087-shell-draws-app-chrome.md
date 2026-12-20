# T-087 — The Preview app and no-code apps draw the toolbar and bottom navigation

Status: done · ADR [0061](../decisions/0061-native-app-chrome-toolbar-and-bottom-navigation.md) ·
Roadmap: I2 follow-up (owner 2026-12-20) · Depends on: T-086 · Module: app-shell, docs

## Goal (owner)

"Dodaj toolbar i nawigację do Preview, ale toolbar też powinien być opcjonalny dla ekranu, nie każdy
ekran go musi mieć" (2026-12-20).

## Done

- `ComposeCastApp`: one back stack (home from `/brand`) without navigation items; with them
  `rememberComposeCastTabs` (one flow and back stack per tab, Back at a tab root = first tab, the
  selected tab again = its first screen). `/navigation` is reloaded on Refresh and on resume; a
  spinner until it is known, so the first screen does not flash before the tabs. A linked draft
  opens in the selected tab.
- `ShellChrome.kt`: the screen's top app bar (`navigation` auto/close/none, up to 3 catalog-icon
  actions through the shell's action handling then `ComposeCastNavigator.perform`), the shell's
  icons as icons or in a ⋮ menu next to the screen's actions, `FrameNavigationBar`, the Preview
  app's floating ⋮ (Refresh, AI chat, Settings) when the toolbar is hidden, status bar icons by what
  is under them (restored when leaving for Settings or the chat).
- `ShellState`: `navigationIconName`, `frameActionsInOverflow`, `showsFloatingControls` (+ tests).
- Toolbar optional per screen = the existing `"toolbar": {"hidden": true}` (format docs say so).

## Verify

`./gradlew :app-shell:testDebugUnitTest` (`ShellStateTest`); on the emulator (2026-12-20): the
Preview app on the Address Book data (tabs, + opens the form with X and no bar, About with a hidden
toolbar and the floating ⋮, Back from About to Contacts, Settings) and on a server without
navigation (unchanged frame).

## Follow-ups

- The admin phone preview draws the chrome: [T-088](T-088-admin-phone-preview-chrome.md).
