# 0064 — Toolbar controlled entirely by the admin panel; Preview controls in a sticky notification

- Status: Accepted (2026-12-20, owner)
- Date: 2026-12-20
- Amends: [0061](0061-native-app-chrome-toolbar-and-bottom-navigation.md) (`app-shell` toolbar and floating Preview controls)

## Context

Under ADR 0061, `app-shell` drew the server's toolbar actions and appended its own controls
(`Refresh`, and in `compose-cast Preview` also `Create screens with AI` and `Settings`), collapsing
them into a `⋮` overflow menu when a screen brought its own actions and into a floating `⋮` FAB when
a screen hid its toolbar.

Owner (2026-12-20): the top app bar must be **100% controlled by the admin panel** — neither
`compose-cast Preview` nor branded apps should inject shell controls into the screen's toolbar or
float a button over screens that hide their toolbar. Instead, `compose-cast Preview` should expose
`Refresh`, `Create with AI`, and `Settings` through an always-visible ("sticky") notification.

## Decision

1. **Pure server-driven toolbar in `app-shell`:** `FrameTopBar` draws only the screen's `navigation`
   icon, `title`, and `toolbar.actions`. No shell `Refresh`, no `⋮` overflow for shell actions, and
   no floating Preview FAB. Apps that want a refresh button in a toolbar add a `reload` toolbar
   action in the admin panel.
2. **Sticky Preview notification (`PreviewNotification`):** when `@bool/composecast_preview` is true,
   connected to a server, and in the foreground (`ON_START`–`ON_STOP`), `ComposeCastActivity` posts an
   ongoing, silent notification on an `IMPORTANCE_HIGH` channel (`composecast_preview_controls_high`,
   no sound, vibration or badge, so it sorts to the top of the shade) with three actions (`PendingIntent.getActivity` →
   `singleTop` `onNewIntent`): `Refresh`, the extension's `shortLabel` (`Create with AI`), and
   `Settings`.
   - Shown only while `compose-cast Preview` is in the foreground: cancelled on `ON_STOP` and on
     disconnect (`ConnectScreen`), re-posted on `ON_START`/`ON_RESUME`. Android 14+ lets the user
     swipe away any ongoing notification, so its delete intent re-posts it at once while Preview
     is in the foreground (`PreviewControlsNotification.Reposter`).
   - Switching directly between `Refresh`, `Create with AI`, and `Settings` works even while one of
     the Preview screens is already open.
3. **Permission & posting scoped strictly to Preview:** `POST_NOTIFICATIONS` and
   `PreviewControlsNotification` (`NotificationManager.notify`) live in `app-authoring`, which
   `ComposeCastAppPlugin` adds only when `app.preview=true`. Branded apps (`app-shell` alone) never
   declare `POST_NOTIFICATIONS` or contain notification-posting bytecode.
4. **Denied notifications fallback:** if `POST_NOTIFICATIONS` is denied or disabled, the toolbar stays
   untouched; a translucent floating `⋮` button (`PreviewFallbackMenu`) appears in the bottom-right
   corner with `Refresh`, `Create screens with AI`, `Settings`, and an `Enable notification` item
   opening Android notification settings.

## Consequences

- Every screen in `compose-cast Preview` matches the branded app pixel-for-pixel, including hidden
  toolbars.
- The notification never clutters the shade once the user leaves `compose-cast Preview`.
- Maestro flows for `app-preview` grant notifications (`permissions: { all: allow }`) and swipe down
  the notification shade to tap `Create with AI` or `Settings`.

## How to verify it still holds

`./gradlew :app-shell:testDebugUnitTest :app-shell:lintDebug :app-preview:lintDebug`; confirm
`POST_NOTIFICATIONS` appears only in `app-preview`'s merged manifest and not in `app-template`.
