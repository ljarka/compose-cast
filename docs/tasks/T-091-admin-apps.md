# T-091 — Several apps per server: apps in the admin panel, roles per app

Status: queued (after T-090) · ADR [0062](../decisions/0062-several-apps-per-server.md) · Roadmap: M3 ·
Depends on: T-089, T-090 · Module: server-admin, server-store, docs

## Goal (owner)

Like Google Play: first the apps list (always, even with 1 app), then inside an app its Screens,
Components, Navigation, Templates, Settings, Agents. Every link carries the app's slug.

## Do

1. **Apps page** `/admin/apps` (`apps.ftl`, granat language ADR 0043): one card per app (name,
   slug, the app's `/{slug}` URL + QR to `/{slug}/connect`, user's role on that app, number of
   screens, thumbnail of `main` with chrome like the screens list). Empty state when 0 apps exist.
   Server admins: **Create app** (slug with live validation, name, start: empty / one of the bundled
   templates → drafts as Templates does today), **Delete** (type the slug to confirm; allowed even
   for the last app), **Make default**.
2. **App context:** every app page moves under `/admin/apps/{slug}/…` (including media:
   `/admin/apps/{slug}/media/generate` and `/admin/apps/{slug}/media/{id}`); a header switcher (app
   name + menu of apps + "All apps") is always shown inside an app. `/admin` **always** opens
   `/admin/apps` (even when there is 1 app). Old `/admin/screens…`, `/admin/components…`,
   `/admin/navigation`, `/admin/templates`, `/admin/settings`, `/admin/agents` redirect to the default
   app (or `/admin/apps` when 0 apps exist). Update `docs/admin-ui-map.md` ids.
3. **Rename** = the name field in the app's Settings (`apps.name` = single source of truth, synced
   with `BrandConfig.name`, ADR 0062 §2); the slug is shown read-only with "cannot be changed".
   `DraftUndoHistory` is keyed by `(slug, screenId)` so undo/redo never collides across apps.
4. **Roles per app:** central policy resolves the role for `(user, app)`: server `admin` → admin;
   else `app_members` (`editor` or `admin`); else **`viewer` (read-only by default)** (ADR 0062 §8).
   `/admin/users` (server admins) manages accounts (`admin` vs regular user) and per-app
   `editor`/`admin` permissions; an app admin can grant/revoke `editor`/`admin` on their app for
   existing accounts.
5. **Server-level settings & AI:** AI providers (server admins), AI lessons (`ai_lessons`, editors+
   or admins), and `admin.debugMode` (server admins) live on a server-level Settings / AI page (top
   level, not per app). Agent tokens stay per app on `/admin/apps/{slug}/agents`.
6. AI, phone preview, preview renderer and Templates pages use the app from the URL.

## Done when

- Playwright: `/admin` always lands on `/admin/apps` (even with 1 app); create an app from a
  template → its screens list; an editor of app A sees app B read-only, gets 403 on edits to app B,
  and can edit app A; old URL redirects; delete requires the slug and works even on the last app;
  `admin.debugMode` and `ai_lessons` are server-wide.
- `./scripts/admin-screenshots.sh` re-run; README screenshots current (look at the PNGs).
- `server-admin/AGENTS.md`, `docs/admin-editor.md`, `docs/admin-ui-map.md`, history.

## Next

T-092 (agent tokens and the phone authoring chat per app).
