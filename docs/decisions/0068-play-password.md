# 0068 — One optional password for `/play`

- Status: Superseded by [0069](0069-server-password.md) (§3 and §4 still describe `/play`)
- Date: 2026-12-22
- Amends: [0066](0066-public-play-page.md) §2 (no login, no cookies)

## Context

Anyone who knows the server's address could open every app in a browser. The owner wants `/play` behind a
password that a server admin sets in "Live links" on the Apps page.

## Decision

1. **One password per server**, for every `[/{slug}]/play`. None is set by default: `/play` stays open.
   Files mode has no admin panel, so it has no password.
2. The server stores a bcrypt hash (`play.passwordHash` in `server_settings`). Wrong attempts are limited
   per client address, like the admin login.
3. A locked `GET` answers 401 with a form. The form's `POST` answers with **the page itself**, plus an
   `HttpOnly`, `SameSite=Lax` cookie for 7 days: `<expiry>.<HMAC keyed with the hash>`. A new password ends all.
4. **Framing still works.** Browsers drop that cookie in a frame on another site, so the framing page may
   add `#password=…` to the address; the form sends it once. A fragment is not sent in requests or logged.
5. It locks **the page, not the app**: `/screens`, `/brand`, `/updates` and `/events` stay public, because
   installed apps use them without credentials. The panel says so next to the field.

## Consequences

- Do not present it as protection of an app's content. That needs credentials in `sdk-android`: a new ADR.
- Anyone who can read a framing page can read the password in its address.
- Without TLS the password crosses the network in clear text.

## How to verify it still holds

`LiveLinksTest`, `AppsPagesTest`, `AppsPlaywrightTest`.
