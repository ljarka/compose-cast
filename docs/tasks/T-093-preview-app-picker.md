# T-093 — Several apps per server: choose the app in the Preview app

Status: queued (after T-092) · ADR [0062](../decisions/0062-several-apps-per-server.md) · Roadmap: M5 ·
Depends on: T-090 (T-092 for the chat) · Module: app-shell, app-preview, app-authoring, sdk-android (client call), docs

## Goal (owner)

"W compose-cast preview na ekranie Settings powinna być też możliwość wyboru aplikacji jak się
podepnie serwer https://cast.jarka.club i testować dowolną z nich" (2026-12-20). Owner's choice:
switching apps exists **only** in `compose-cast-preview` (branded/template apps stay pinned to one
`https://host/{slug}` URL); a link selects the app, Settings switches, the last choice is remembered
per server, and switching never signs out of the authoring chat.

## Do

1. `GET /apps` client call (in `app-shell` or `ComposeCastClient.getApps()` — called against the
   **server root**, never an app URL; 404 = an older server = one app at the root). Keep app
   switching strictly inside `app.preview=true` (`app-preview` / `app-shell`).
2. `PreviewConnection`: stores the server root and, **per server**, the chosen slug
   (`SharedPreferences` key per server root URL). Both a link
   `composecast://connect?url=https://host/allegro` (from `/allegro/connect`) and a manually typed
   `https://host/allegro` are split into `serverRootUrl` + `appSlug` by probing `/apps` on the URL
   first and, on 404, on the parent path without the last segment (matching `slug` in `/apps`); the
   app's client URL = `serverRootUrl + "/$appSlug"`.
3. Connecting a server without a slug: one app → open it; several → the remembered app, else the
   default app (the user can switch in Settings); 0 apps → show empty/error state.
4. Settings (`PreviewSettingsScreen`): under the server address, an **App** row listing `/apps`
   (name + slug, the current one checked); choosing one restarts the flow on that app (new client,
   new navigation and brand, back stack cleared) while keeping the authoring chat session.
5. `ShellExtension.Content` receives `serverRootUrl` + `appSlug`, so the authoring chat
   (`app-authoring`) follows the chosen app without signing out.

## Done when

- Unit tests: link and typed-URL parsing with and without a slug, per-server memory, older server
  without `/apps`, 0 apps.
- Maestro flow `app-preview/maestro/switch-app.yaml`: connect to a server with two apps, switch in
  Settings, the other app's `main` shows; restart keeps the choice; authoring chat stays signed in
  (verified on the emulator, rule 5).
- `app-preview/AGENTS.md`, `app-shell/AGENTS.md`, `docs/guides/android-sdk.md` (server URL with a
  slug), README "Preview app" section, `docs/feature-checklist.md`, history.

## Next

Later: export/import of one app between servers (ADR 0062 §2), when the owner asks.
