# T-091 — Several apps per server: apps in the admin panel, roles per app

Status: queued (after T-090) · ADR [0062](../decisions/0062-several-apps-per-server.md) · Roadmap: M3 ·
Depends on: T-089, T-090 · Module: server-admin, server-store, docs

## Goal (owner)

Like Google Play: first the apps, then inside an app its Screens, Components, Navigation, Templates,
Settings, Agents. A server with one app looks as today.

## Do

1. **Apps page** `/admin/apps` (`apps.ftl`, granat language ADR 0043): one card per app the user
   can see (name, slug, the app's URL + QR to `/{slug}/connect`, number of screens, thumbnail of
   `main` with chrome like the screens list). Server admins: **Create app** (slug with live
   validation, name, start: empty / one of the bundled templates → drafts as Templates does today),
   **Delete** (type the slug to confirm), **Make default**.
2. **App context:** every app page moves under `/admin/apps/{slug}/…`; a header switcher (app name +
   menu of the user's apps) shown only when the user can see more than one app. `/admin` → the
   apps list, or straight into the app when there is one. Old `/admin/screens…`,
   `/admin/components…`, `/admin/navigation`, `/admin/templates`, `/admin/settings`,
   `/admin/agents` redirect to the default app (bookmarks and README links keep working). Update
   `docs/admin-ui-map.md` ids.
3. **Rename** = the name field in the app's Settings (the brand's app name, ADR 0062 §2); the slug
   is shown read-only with "cannot be changed".
4. **Roles per app:** central policy resolves the role for `(user, app)`: server `admin` → admin;
   else `app_members`; none → 404 (do not reveal the app). `/admin/users` (server admins) gets a
   per-app role column/editor; an app admin can add existing accounts to their app.
5. **Server-wide vs per app on the Agents page:** AI providers (server admins) stay server-wide and
   move to a server-level page (or a server section of Agents); AI lessons and agent tokens are per
   app.
6. AI, phone preview, preview renderer and Templates pages use the app from the URL.

## Done when

- Playwright: create an app from a template → its screens list; an editor of app A sees no app B
  (list and direct URL → 404); a single-app server shows no switcher and `/admin` lands on Screens;
  old URL redirects; delete requires the slug.
- `./scripts/admin-screenshots.sh` re-run; README screenshots current (look at the PNGs).
- `server-admin/AGENTS.md`, `docs/admin-editor.md`, `docs/admin-ui-map.md`, history.

## Next

T-092 (agent tokens and the phone authoring chat per app).
