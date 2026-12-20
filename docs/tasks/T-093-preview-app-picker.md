# T-093 — Several apps per server: choose the app in the Preview app

Status: queued (after T-092) · ADR [0062](../decisions/0062-several-apps-per-server.md) · Roadmap: M5 ·
Depends on: T-090 (T-092 for the chat) · Module: app-shell, app-preview, app-authoring, sdk-android (client call), docs

## Goal (owner)

"W compose-cast preview na ekranie Settings powinna być też możliwość wyboru aplikacji jak się
podepnie serwer https://cast.jarka.club i testować dowolną z nich" (2026-12-20). Owner's choice:
a link selects the app, Settings switches, the last choice is remembered per server.

## Do

1. `ComposeCastClient.getApps()` (`GET /apps`; 404 = an older server = one app at the root).
2. `PreviewConnection`: stores the server root and, **per server**, the chosen slug
   (`SharedPreferences` key per server URL). A link `composecast://connect?url=https://host/allegro`
   (from `/allegro/connect`) is split into server root + slug using `/apps` (the slug is the URL's
   last path segment when `/apps` lists it); the app's URL = root + `/{slug}`.
3. Connecting a server without a slug: one app → open it; several → the remembered app, else the
   default app (the user can switch in Settings).
4. Settings (`PreviewSettingsScreen`): under the server address, an **App** row listing `/apps`
   (name + slug, the current one checked); choosing one restarts the flow on that app (new client,
   new navigation and brand, back stack cleared). Hidden when the server has one app.
5. The authoring chat (`app-authoring`) follows the chosen app.

## Done when

- Unit tests: link parsing with and without a slug, per-server memory, older server without `/apps`.
- Maestro flow `app-preview/maestro/switch-app.yaml`: connect to a server with two apps, switch in
  Settings, the other app's `main` shows; restart keeps the choice (verified on the emulator, rule 5).
- `app-preview/AGENTS.md`, `app-shell/AGENTS.md`, `docs/guides/android-sdk.md` (server URL with a
  slug), README "Preview app" section, `docs/feature-checklist.md`, history.

## Next

Later: export/import of one app between servers (ADR 0062 §2), when the owner asks.
