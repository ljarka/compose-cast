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
`https://cast.jarka.club/allegro` or `https://cast.jarka.club/inpost`. Existing single-app
installations on a root URL must keep working. The compose-cast Preview app must let you pick any
app of a connected server in Settings (owner, 2026-12-20).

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
   `media`, `api`, `static`, `assets`) and a **display name**. `apps.name` is the single source of
   truth for the display name (also exposed as `BrandConfig.name` on `/brand`; renaming in Settings
   updates `apps.name` and the brand, never the slug, because installed apps carry the slug in their
   server URL; the redundant `app.name` setting key is removed). A different slug = a new app. First
   version: **create** (empty or from a template), **rename**, **delete** (admins, with confirmation
   by typing the slug). Even the last remaining app on the server may be deleted (leaving 0 apps;
   clients pointing to it simply get 404 and show their error screen). Export/import of an app is a
   later task.
3. **Per app:** screens, components, brand, home screen, navigation, screen order, history, preview
   (`__preview`) screens, chat turns, and media. **Per server (shared):** user accounts and
   sessions, AI provider settings (assistant + image generation), AI lessons (`ai_lessons` —
   protocol/model lessons apply to every app), **MCP agent tokens** (owner 2026-12-20: one shared
   token per server, scoped by the account's role on each app), `admin.debugMode` (server
   settings), and the bundled templates (they create an app's screens).
4. **URLs: a path prefix.** Every public endpoint of an app is served under `/{slug}`:
   `/{slug}/screens/{id}` (+ `/live`, `/debug`), `/{slug}/brand`, `/{slug}/navigation`,
   `/{slug}/connect`, `/{slug}/media/{id}`. An app's server URL is **always** `https://host/{slug}`
   (even on a single-app server; links and QR codes always include `/{slug}`). Subdomains were
   rejected (wildcard DNS and certificates make self-hosting harder).
5. **Backwards compatibility for installed apps.** When the server has apps, one of them is the
   **default app**: it is also served at the root (`/screens/{id}`, `/brand`, …), so every app
   already installed on a root URL keeps working. When 0 apps exist, the root returns 404; creating
   the first app makes it default. The schema migration creates the app `default` (name from the
   current brand) and moves all existing per-app rows into it.
6. **`GET /apps` is public** (owner): `[{slug, name, default, url}]`, like every live screen today.
   Files mode (no database) has exactly one app, the default; `/apps` lists it so the Preview app
   works the same against both modes. Several apps need admin mode.
7. **Admin.** `/admin` **always** opens the apps list (`/admin/apps`, Google Play's "All apps"),
   even when the server has one app (or zero apps), so creating another app is always one click
   away. App pages live under `/admin/apps/{slug}/…` (Screens, Components, Navigation, Templates,
   Settings); server pages stay at the top level (Apps, Agents / MCP tokens, Server settings / AI
   providers & AI lessons, Users). Old `/admin/screens…` URLs redirect to the default app (or
   `/admin/apps` if none exists).
8. **Roles per app.** Accounts stay per server. The global role `admin` = server admin (full access
   to every app, users, server settings, AI providers, AI lessons, creating and deleting apps). Every
   other account has **read-only (`viewer`) access to all apps by default**; to edit or administer an
   app, it must be granted a per-app role (`editor` or `admin`) in `app_members`. The migration gives
   every existing `editor` account `editor` on `default` (existing `viewer`s need no row because
   read-only access to all apps is the default).
9. **Agents (owner 2026-12-20).** MCP agent tokens are **server-wide** (shared across all apps on
   the server, managed on `/admin/agents`); `list_apps` lists every app with the token's effective
   role (`min(token.role, account's role on that app)`), and every app-scoped MCP tool accepts an
   optional `app` slug (defaulting to the server's default app). The phone authoring chat (mobile
   API) authenticates against the **server root** (one session across all apps, never logged out
   when switching apps) and targets the app the Preview app is currently connected to (chat per
   screen within that app).
10. **Preview app only** (owner): switching apps is a Preview app feature (`app.preview=true`);
    branded/template apps connect to one fixed `https://host/{slug}` URL. In the Preview app, a
    `/{slug}/connect` link (the admin's QR code) selects that app directly; Settings lists the
    server's apps from `/apps` (at the server root) and switches between them; the last chosen app
    is remembered **per server**. An older server without `/apps` = its root, one app.

## Consequences

- One VPS serves several products, every user can browse all apps read-only, and editing is scoped
  per app.
- Almost every `server-store` table gains `app_id`; every store call, admin route, MCP tool,
  in-memory editor state (`DraftUndoHistory`, `PreviewScreens`) and the preview renderer call take
  an app. Done in small tasks: T-089 (store) → T-090 (serving) → T-091 (admin) → T-092 (agents +
  phone chat) → T-093 (Preview app).
- `sdk-android` needs no API change: the app's server URL simply includes `/{slug}`. Branded apps
  (`compose-cast.properties`) put the slug in `app.serverUrl`.
- A slug can never be renamed; mistakes are fixed by creating a new app (and, later, export/import).
- `/apps` reveals app names to anyone who knows the server address (accepted by the owner).

## How to verify it still holds

- `server-app` tests: two apps serve different `main` screens under `/{slug}/screens/main`, the
  default app also at `/screens/main`, `/apps` lists both (T-090).
- `server-store` tests: a v8 database migrates into the app `default` with every row kept (T-089).
- Playwright: an editor of app A can view app B read-only, is refused edits on app B (403), and can
  edit app A; `/admin` always opens the apps list (T-091).
- Maestro `app-preview/maestro/`: switching the app in Settings shows the other app's `main` without
  signing out of the authoring chat (T-093).
