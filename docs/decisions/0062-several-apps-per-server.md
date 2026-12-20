# 0062 — Several apps on one server (like apps on one Google Play developer account)

- Status: Accepted (2026-12-20, owner)
- Date: 2026-12-20
- Supersedes: guiding principle 4 "One server = one product" and the "one server serves one product"
  sentence of the multi-tenant non-goal in [specs/mission.md](../../specs/mission.md)
- Builds on: [0016](0016-admin-storage-sqlite.md) (admin database, accounts, two modes),
  [0024](0024-generic-preview-app.md) / [0026](0026-preview-connect-page.md) (Preview app, `/connect`),
  [0060](0060-mcp-tools-for-agents.md) (agent tokens), [0061](0061-native-app-chrome-toolbar-and-bottom-navigation.md)
  (navigation per app)

## Context

The owner wants one compose-cast server to serve several apps, as one Google Play developer account
holds several apps: first you create an app (e.g. "Allegro", "InPost"), then you work on its
Screens, Components, Navigation, Templates, Settings, Users and Agents. An app connects to
`https://cast.jarka.club/allegro` or `https://cast.jarka.club/inpost`. A server with a single app
must keep working exactly as today. The compose-cast Preview app must let you pick any app of a
connected server in Settings (owner, 2026-12-20).

Until now everything was one product per server: `screens`, `components`, `app_settings` (brand,
home screen, navigation, screen order), chat turns, AI lessons, media and agent tokens in one SQLite
file, served at the root (`/screens/{id}`, `/brand`, `/navigation`, `/connect`, `/media/{id}`).
`sdk-android` builds every request as `"${config.serverUrl}/…"` and resolves server-relative images
(`/media/…`) against the same base URL, so a base URL with a path prefix works without SDK changes.

## Decision (owner 2026-12-20: recommendations accepted, open points chosen)

1. **What this is and is not.** Several apps of **one owner or team** on their own self-hosted
   server. Still **not** a hosted multi-tenant service: no sign-up, no billing, no isolation between
   strangers. The principle becomes "one server = one team"; the multi-tenant non-goal stays.
2. **An app** has an immutable **slug** (`[a-z][a-z0-9-]{1,31}`, unique; not a reserved first path
   segment: `admin`, `apps`, `screens`, `brand`, `navigation`, `connect`, `version`, `health`,
   `media`, `api`, `static`, `assets`) and a **display name**. The display name is the brand's app
   name (one field, edited in Settings): renaming changes it, never the slug, because installed apps
   carry the slug in their server URL. A different slug = a new app. First version: **create** (empty
   or from a template), **rename**, **delete** (admins, with confirmation by typing the slug).
   Export/import of an app is a later task.
3. **Per app:** screens, components, brand, home screen, navigation, screen order, history, preview
   (`__preview`) screens, chat turns, AI lessons, media and agent tokens. **Per server (shared):**
   user accounts and sessions, AI provider settings (assistant + image generation), the bundled
   templates (they create an app's screens).
4. **URLs: a path prefix.** Every public endpoint of an app is served under `/{slug}`:
   `/{slug}/screens/{id}` (+ `/live`, `/debug`), `/{slug}/brand`, `/{slug}/navigation`,
   `/{slug}/connect`, `/{slug}/media/{id}`. An app's server URL is `https://host/{slug}`. Subdomains
   were rejected (wildcard DNS and certificates make self-hosting harder).
5. **Single-app servers stay as they are.** One app is the server's **default app**: it is also
   served at the root (`/screens/{id}`, `/brand`, …), so every app already installed keeps working.
   The schema migration creates the app `default` (name from the current brand) and moves all
   existing rows into it. While a server has one app, the admin shows no app switcher.
6. **`GET /apps` is public** (owner): `[{slug, name, default, url}]`, like every live screen today.
   Files mode (no database) has exactly one app, the default; `/apps` lists it so the Preview app
   works the same against both modes. Several apps need admin mode.
7. **Admin.** `/admin` opens the apps list (Google Play's "All apps"); a single-app server goes
   straight to its default app. App pages live under `/admin/apps/{slug}/…` (Screens, Components,
   Navigation, Templates, Settings, Agents); server pages stay at the top level (Apps, Users, AI
   providers). Old `/admin/screens…` URLs redirect to the default app.
8. **Roles per app.** Accounts stay per server. The global role `admin` = server admin (every app,
   users, AI providers, creating and deleting apps). Everyone else gets a role **per app**
   (`viewer` < `editor` < `admin` of that app) in `app_members`; no membership = the app is invisible
   to them. The migration gives every non-admin account its current role on the default app.
9. **Agents.** An agent token belongs to one app, chosen when it is created; the MCP endpoint
   `/admin/api/mcp` resolves the app from the token, so the tools need no `app` argument. The phone
   authoring chat (mobile API) works on the app the Preview app is connected to.
10. **Preview app** (owner): a `/{slug}/connect` link (the admin's QR code) selects that app
    directly; Settings lists the server's apps from `/apps` and switches between them; the last
    chosen app is remembered **per server**. An older server without `/apps` = its root, one app.

## Consequences

- One VPS serves several products, and editors see only the apps they belong to.
- Almost every `server-store` table gains `app_id`; every store call, admin route, MCP tool and the
  preview renderer call take an app. Done in small tasks: T-089 (store) → T-090 (serving) → T-091
  (admin) → T-092 (agents + phone chat) → T-093 (Preview app).
- `sdk-android` needs no API change: the app's server URL simply includes `/{slug}`. Branded apps
  (`compose-cast.properties`) put the slug in `app.serverUrl`.
- A slug can never be renamed; mistakes are fixed by creating a new app (and, later, export/import).
- `/apps` reveals app names to anyone who knows the server address (accepted by the owner).

## How to verify it still holds

- `server-app` tests: two apps serve different `main` screens under `/{slug}/screens/main`, the
  default app also at `/screens/main`, `/apps` lists both (T-090).
- `server-store` tests: a v8 database migrates into the app `default` with every row kept (T-089).
- Playwright: an editor of one app does not see the other in `/admin` (T-091).
- Maestro `app-preview/maestro/`: switching the app in Settings shows the other app's `main` (T-093).
