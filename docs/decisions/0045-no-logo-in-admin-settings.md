# 0045 — No logo in the admin's App Settings: developers own their app's icon

- Status: Accepted
- Date: 2026-12-10

## Context

App Settings (T-007 A5) had a logo upload: a square PNG/JPEG stored as Base64 in `app_settings`
(`app.icon`), shown only as a thumbnail on `/admin/settings`. It was never part of `BrandConfig`
and no screen or app read it; its only planned consumer was the no-code app export (T-010), which
ADR 0040 deferred. compose-cast is now for Android developers (ADR 0040): they build their own
app, which already sets its launcher icon (`app.icon` in `compose-cast.properties`, or their own
resources). The owner asked to remove the upload (2026-12-10).

## Decision

Remove the logo from App Settings: no upload/remove fields, no `GET /admin/settings/logo`, no
`AppKeys.LOGO`. The settings form stays multipart (text parts only, 64 KiB per field). The app
icon is configured in the app repository only. Amends ADR 0016 (App Settings no longer hold a
logo). Already stored `app.icon`/`app.icon.type` rows are left in place and never read.

## Consequences

- One less unused, unvalidated-at-runtime blob in the admin database and one less route.
- T-010, if ever revived, must take the icon from the app repository, not from the admin.
- `brand.logo` (a logo on screens) would be a new `BrandConfig` field and a new decision.

## How to verify it still holds

`SettingsPagesTest` asserts there is no `name="logo"` input and `/admin/settings/logo` is 404;
`grep -rn "AppKeys.LOGO" server-admin/src` finds nothing.
