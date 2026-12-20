# T-089 — Several apps per server: apps in the admin database

Status: ready · ADR [0062](../decisions/0062-several-apps-per-server.md) · Roadmap: M1 (owner 2026-12-20) ·
Depends on: — · Module: server-store, server-admin (callers only), server-app (callers only)

## Goal (owner)

"Chciałbym żeby compose-cast-server miał możliwość obsługi kilku aplikacji. Najpierw tworzymy
aplikację np. Allegro, InPost a później dopiero Screens, Components, Navigation, Templates, Settings,
Users, Agents" (2026-12-20). This task is the storage only: nothing visible changes yet, every
caller works on the default app.

## Do

1. Schema v9 (`SCHEMA_VERSION = 9`, one migration transaction):
   - `apps` (`id` = slug, `name`, `is_default`, `created_at`, `created_by`); exactly one default.
   - `app_members` (`app_id`, `user_id`, `role` text `viewer|editor|admin`; PK both ids).
   - `app_id` (FK → `apps`) in `screens`, `screen_history`, `components`, `component_history`,
     `app_settings` (key becomes `(app_id, key)`), `screen_chat_turns`, `ai_lessons`,
     `media_assets`, `agent_tokens`. Screen/component ids are unique **per app** (PK `(app_id, id)`).
   - Server-wide settings (AI providers) move to a new `server_settings` key/value table.
   - Migration: create app `default` (name = the current brand's name, else "App"), move every row
     into it, give every non-`admin` user an `app_members` row with their current role.
2. `AppStore`: `list()`, `listFor(user)` (server admins: all; others: their memberships), `get(slug)`,
   `default()`, `create(slug, name, by)` (slug rules + reserved words from ADR 0062 §2, in one place:
   `AppSlug`), `rename`, `delete` (cascades every per-app table in one transaction; the default app
   cannot be deleted while other apps exist — make another one default first), `setDefault`,
   `members`/`setMember`/`removeMember`.
3. Every per-app store (`ScreenStore`, `ComponentStore`, `SettingsStore`, `ScreenChatStore`,
   `AiLessonStore`, `MediaStore`, `AgentTokenStore`) takes the app: preferred shape
   `store.forApp(slug)` returning a scoped view, so callers change in one place each.
4. Callers in `server-admin` / `server-app` / `server-mcp` pass the default app (`AppStore.default()`);
   no behaviour change.

## Done when

- A v8 test database (fixture) opens as v9 with every screen, component, setting, chat turn, lesson,
  media asset and token in `default`, byte-identical JSON; users keep their access.
- Two apps can hold a screen with the same id; deleting one app leaves the other untouched.
- `./scripts/verify.sh` green, `:server-admin:playwrightTest` green (unchanged behaviour).
- `server-store/AGENTS.md` (tables, `SCHEMA_VERSION`), history entry.

## Next

T-090 (serve apps under `/{slug}`).
