# T-089 — Several apps per server: apps in the admin database

Status: ready · ADR [0062](../decisions/0062-several-apps-per-server.md) · Roadmap: M1 (owner 2026-12-20) ·
Depends on: — · Module: server-store, server-admin (callers only), server-app (callers only)

## Goal (owner)

"Chciałbym żeby compose-cast-server miał możliwość obsługi kilku aplikacji. Najpierw tworzymy
aplikację np. Allegro, InPost a później dopiero Screens, Components, Navigation, Templates, Settings,
Users, Agents" (2026-12-20). This task is the storage only: nothing visible changes yet, every
caller works on the default app.

## Do

1. Schema v9 (`SCHEMA_VERSION = 9`, one migration transaction; note: SQLite cannot `ALTER TABLE` a
   primary key, so tables whose PK changes — `screens`, `components`, `app_settings` — are rebuilt
   via `CREATE new → INSERT SELECT → DROP → RENAME` with `PRAGMA foreign_keys = OFF` around the
   migration and `PRAGMA foreign_key_check` after):
   - `apps` (`id` = slug, `name`, `is_default`, `created_at`, `created_by`); 0 or 1 default (0 only
     when there are 0 apps; creating the first app makes it default). `apps.name` is the single
     source of truth for the app's display name (redundant `app.name` in `app_settings` is dropped).
   - `app_members` (`app_id`, `user_id`, `role` text `editor|admin`; PK both ids). Every logged-in
     user has read-only (`viewer`) access to all apps by default; `app_members` grants edit/admin
     rights per app (ADR 0062 §8).
   - `app_id` (FK → `apps`) in `screens`, `screen_history`, `components`, `component_history`,
     `app_settings` (key becomes `(app_id, key)`), `screen_chat_turns`, `media_assets`,
     `agent_tokens`. Screen/component ids are unique **per app** (PK `(app_id, id)`).
   - `ai_lessons` stays **server-wide** (no `app_id`; protocol/model lessons apply to every app).
   - Server-wide settings (`ai.*`, `ai.image.*`, `admin.debugMode`) move to a new `server_settings`
     key/value table (`ServerSettingsStore`).
   - Migration: create app `default` (name = the current brand's name or `app.name`, else "App"),
     move every per-app row into it, move `ai.*`/`ai.image.*`/`admin.debugMode` into
     `server_settings`, drop `app.name`, and give every existing `editor` user an `app_members` row
     (`editor` on `default`; `viewer`s need no row because read-only access to all apps is default).
2. `AppStore`: `list()`, `get(slug)`, `default()` (nullable when 0 apps exist), `create(slug, name,
   by)` (slug rules + reserved words from ADR 0062 §2, in one place: `AppSlug`; sets `is_default`
   when creating the first app), `rename` (updates `apps.name`), `delete` (cascades every per-app
   table in one transaction; refuses deleting the default app while other apps exist — make another
   default first — but **allows** deleting the last remaining app, leaving 0 apps), `setDefault`,
   `members`/`setMember`/`removeMember`/`roleFor(user, slug)`.
3. Every per-app store (`ScreenStore`, `ComponentStore`, `SettingsStore`, `ScreenChatStore`,
   `MediaStore`, `AgentTokenStore`) takes the app: preferred shape `store.forApp(slug)` returning a
   scoped view, so callers change in one place each. `AiLessonStore` stays unscoped (server-wide).
4. Callers in `server-admin` / `server-app` / `server-mcp` pass the default app (`AppStore.default()`);
   server-wide settings (`ai.*`, `admin.debugMode`) read from `ServerSettingsStore`; no behaviour
   change yet.

## Done when

- A v8 test database (fixture) opens as v9 with every screen, component, per-app setting, chat turn,
  media asset and token in `default`, byte-identical JSON; `ai.*` and `admin.debugMode` in
  `server_settings`; `ai_lessons` untouched; `editor` users keep edit access on `default`.
- Two apps can hold a screen with the same id; deleting one app leaves the other untouched;
  deleting the last remaining app leaves 0 apps (`default() == null`) and creating a new one makes
  it default.
- `./scripts/verify.sh` green, `:server-admin:playwrightTest` green (unchanged behaviour).
- `server-store/AGENTS.md` (tables, `SCHEMA_VERSION`), history entry.

## Next

T-090 (serve apps under `/{slug}`).
