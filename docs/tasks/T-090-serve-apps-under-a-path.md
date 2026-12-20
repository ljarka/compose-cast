# T-090 — Several apps per server: serve every app under `/{slug}`, `GET /apps`

Status: queued (after T-089) · ADR [0062](../decisions/0062-several-apps-per-server.md) · Roadmap: M2 ·
Depends on: T-089 · Module: server-app, sdk-server, docs

## Goal

`https://cast.jarka.club/allegro` and `https://cast.jarka.club/inpost` are two apps' server URLs;
`https://cast.jarka.club` keeps serving the default app, so installed apps keep working.

## Do

1. `LiveScreens` becomes per app: a registry (screens, home, navigation, brand, previews) per slug,
   built lazily from the store and swapped on publish as today (`replace`, `replaceHome`, … take the
   slug). Live fan-out (`LiveScreenHub`) keys by `(slug, screen id)`. `BrandConfig.name` comes from
   `apps.name` (single source of truth).
2. Routes: mount the existing public routes twice — under `/{slug}` and at the root for the default
   app (when one exists) — from one function (`appRoutes(app)`), so they cannot drift:
   `screens/{id}` (+ `live`, `debug`), `screens`, `brand`, `navigation`, `connect`, `media/{id}`.
   Unknown slug (or root when 0 apps exist) → 404 JSON `ErrorResponse("unknown_app")`. `/health`,
   `/version` stay server-wide.
3. `GET /apps` (public, `no-cache`): `[{slug, name, default, url}]`, `url` from
   `ConnectPage.serverUrl(call)` + `/{slug}`. Files mode: the single app, slug `default`.
4. `/{slug}/connect` hands `https://host/{slug}` to the Preview app (the link's `url` parameter);
   root `/connect` also hands `https://host/{defaultSlug}` (links always carry the app's slug,
   ADR 0062 §4).
5. Images: documents keep server-relative `/media/{id}` (the SDK resolves it against the app's URL,
   `ClientImages.resolveImageUrl`); `AdminScreens`'s server-side `ImageLoader` resolves `/media/{id}`
   from **that app's** `MediaStore`; check the preview renderer and the in-panel phone preview
   resolve them too.
6. Draft preview `__preview…` screens (`PreviewScreens` keyed by `(owner, slug, screen)`) and the
   preview renderer call are per app.

## Done when

- `server-app` tests: two apps → different `main` at `/a/screens/main` and `/b/screens/main`; the
  default app also at `/screens/main` with the same ETag; `/apps` lists both; `/x/brand` → 404;
  0 apps → `/screens/main` → 404; a live screen of app `a` does not notify subscribers of app `b`;
  media assets are isolated per app.
- Emulator: `app-template` with `app.serverUrl=http://10.0.2.2:8080/<slug>` shows that app
  (Maestro smoke); the demo with the root URL unchanged.
- `server-app/AGENTS.md` endpoints, `docs/screen-json-format.md` (if URLs are mentioned),
  `docs/guides/android-sdk.md` (server URL may contain `/{slug}`), history entry.

## Next

T-091 (admin: apps list, app context, roles per app).
