# 0069 — One optional password for the whole server

- Status: Accepted (2026-12-22, owner)
- Date: 2026-12-22
- Supersedes: [0068](0068-play-password.md) (which locked only the `/play` page)

## Context

With only `/play` locked, anyone could still fetch the screens directly or with the Preview app. The owner
wants the server's apps not to be public, and the app to ask for the password when it connects.

## Decision

1. The password of "Live links" locks **every app of the server**: `/apps`, `/screens`, `/brand`,
   `/navigation`, `/updates`, `/events` and `/play`. Without it: 401 `password_required`. No password is set
   by default. Routes are locked by being built inside `passwordProtected` (`PasswordGate.kt`).
2. **Open on purpose:** `/health`, `/version`, `/connect` and the player's files (needed to get in), `/media/{id}`
   (96-bit random ids that only a screen reveals; image loaders send no headers), `/admin` (own login).
3. Clients send `X-Composecast-Password` (percent-encoded) with every request; `sdk-android` users through
   `ComposeCastConfig.headers`. `/play` uses the pass of ADR 0068 as a header, and for WebSockets, which take
   no headers in a browser, as the query parameter `composecast_pass` (never given to a screen).
4. **A QR code may carry the password:** `/connect#password=…` hands it to the Preview app. The server stores
   only a hash, so the panel's own codes do not; the app then shows a password field.
5. **Phones share an address** (NAT, Docker): a checked password is remembered in memory and never limited, and
   a repeated wrong one is counted once, so one phone cannot lock out the others.

## Consequences

- Preview apps up to v0.28.0 and branded apps (`io.composecast.app`) cannot connect to a locked server.
- Everybody who scans such a QR code has the password. Changing it locks everybody out again; a socket that
  is already open stays open until it reconnects.
- The Preview app keeps the password in its private preferences, per server.
- Without TLS the password crosses the network in clear text.

## How to verify it still holds

`LiveLinksTest`, `AppsPagesTest`, `PreviewLinkTest`, `PreviewAppResolverTest`.
