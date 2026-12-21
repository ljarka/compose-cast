# server-store — AGENTS.md

The admin database (T-007, [ADR 0016](../docs/decisions/0016-admin-storage-sqlite.md)): one SQLite
file, `$COMPOSECAST_DATA_DIR/compose-cast.db`, accessed with Exposed 1.x. Used only in **admin
mode** (`COMPOSECAST_MODE=admin`, wired in `server-app`); files mode never opens it.

## Files

| File | Purpose |
|---|---|
| `StoreDatabase.kt` | `StoreDatabase.open(file)`: connects (WAL, `busy_timeout` 5 s, `foreign_keys = ON`), runs `PRAGMA user_version` migrations (T-053; v9 via `MigrationV9.kt`, T-089; v10 via `MigrationV10.kt`, T-095; v11 `app_aliases` via `MigrationV11.kt`, T-097); `tx {}`, `createTables()`, `ping()`, `schemaVersion()`; `createdFresh` (this `open` created the database: the only time `server-app` seeds files into it); the `AppStore` cache (`appsVersion`, `appsCache`) |
| `MigrationV9.kt`, `MigrationV10.kt` | T-089 (ADR 0062): v8 → v9 table rebuild (`PRAGMA foreign_keys = OFF` outside tx + `foreign_key_check` inside it, before the commit, so a violation rolls back); the default app's name = the brand's top-level `name` (parsed as JSON); creates `apps`/`app_members`/`server_settings`, migrates existing rows into `default`, moves `ai.*`/`admin.debugMode` to `server_settings`, drops `app.name`, grants `editor` users `editor` on `default`. T-095: `MigrationV10` adds `ai_turn_traces` without touching v9 tables |
| `Tables.kt` | `Apps` (`id` = slug, `name`, `is_default`, timestamps), `AppMembers` (`app_id`, `user_id`, `role` `editor`/`admin`), `ServerSettings` (`key`/`value`), `Documents`/`DocumentHistory` (`screens` + `screen_history`, `components` + `component_history`, PK `(app_id, id)`), `AppSettings` (PK `(app_id, key)`), `Users`, `Sessions`, `AgentTokens` (server-wide; databases migrated by the first v9 keep an unused `app_id` with default `'default'`), `MediaAssets` (PK `(app_id, id)`), `ScreenChatTurns` (per app, `app_id`), `AiLessons` (server-wide), `AiTurnTraces` (T-095: per-app `app_id` nullable for server-wide probes, metadata only) |
| `AppStore.kt` | T-089 (ADR 0062): `AppSlug` (pattern + reserved words + `DEFAULT = "default"`); `AppStore`: `list`, `get`, `default` (nullable at 0 apps; all three served from a per-database cache, invalidated by every `create`/`rename`/`setDefault`/`delete`), `create` (first app becomes default), `rename` (`apps.name` = single source of truth), `setDefault`, `delete` (cascades all per-app tables incl. `ai_turn_traces`; refuses default while other apps exist, allows deleting the last app), `members`, `membershipsFor`, `roleFor`, `setMember`, `removeMember` |
| `ServerSettingsStore.kt` | T-089 (ADR 0062): server-wide key/value settings (`admin.debugMode`, `ai.*`, `ai.image.*`, shared across all apps) |
| `ScreenStore.kt` | Scoped per app (`appId = AppSlug.DEFAULT`, `forApp(slug)`): `list`, `get`, `live()`, `saveDraft`, `discardDraft`, `publish`, `publishAll`, `history`, `revision`, `rollback`; `ComponentStore` = the same over `components` (`forApp(slug)`) |
| `UserStore.kt` | Admin accounts + sessions (A2): `list`, `findById`, `findByEmail`, `create`, `createIfNone`, `updateRole`, `updatePassword`, `delete` (also removes `AppMembers`, `AgentTokens`, `ScreenChatTurns`), `createSession`, `sessionUser`, `deleteSession`, `deleteExpiredSessions` |
| `SettingsStore.kt` | Per-app key/value settings (`appId = AppSlug.DEFAULT`, `forApp(slug)`): `BRAND`, `HOME_SCREEN`, `NAVIGATION`, `SCREEN_ORDER` |
| `ScreenChatStore.kt` | T-079/T-089: `screen_chat_turns` scoped per app (`forApp(slug)`): `append`, `turns`, `image`, `turn`, `markUndone` |
| `AiLessonStore.kt` | T-080 (ADR 0050): `ai_lessons` (server-wide, ADR 0062 §3): `add`, `list`, `approved`, `get`, `find`, `approve`, `recordUse`, `countOccurrence`, `delete` |
| `AiTraceStore.kt` | T-095: `ai_turn_traces` (per-turn & `__probe__` diagnostics; sizes/statuses/details only, never user text or payloads): `append`, `attachTurn`, `list(appId?, limit)` |
| `AgentTokenStore.kt` | T-084, server-wide since T-092: `create`, `list(user)`, `use(id)`, `revoke(user, id)`; a token belongs to no app (its role per app is bounded in `server-admin`) |
| `MediaStore.kt` | Per-app `media_assets` (`forApp(slug)`): `save`, `get`, `list` (T-094, MCP `list_media`), `delete` for AI-generated and agent-uploaded images served at `/{slug}/media/{id}` |

## Decisions

- **The store never parses screen JSON.** Callers validate (`ScreenDefinition.problems()`) and pass
  canonical `ScreenJson.encode` text; the module depends on no compose-cast module (ADR 0023: feature
  modules may depend on it, never the other way round).
- **History is append-only:** a rollback publishes the old JSON again as a new row (ADR 0014 semantics).
- Timestamps are ISO-8601 UTC strings (`Instant.toString()`); `Clock` injectable for tests. Session
  expiries are truncated to whole seconds so the strings compare chronologically in SQL.
- Exposed 1.x packages are `org.jetbrains.exposed.v1.core` / `.v1.jdbc` (`eq`, `and` are top-level
  functions; `SchemaUtils.create` = `CREATE TABLE IF NOT EXISTS`). Verified in the 1.6.1 sources
  jar, 2026-11-23. SQLite does not enforce `varchar` lengths; Exposed checks them before writing.
- Schema changes (T-053): tracked via `PRAGMA user_version` (`SCHEMA_VERSION = 11`; v2 adds `users.last_login_at`, v3 adds `media_assets`, v4 adds `screen_chat_turns`, v5 its `screen_json`, v6 adds `ai_lessons`, v7 the chat turns' `image`/`image_mime`, v8 adds `agent_tokens`, v9 adds `apps`/`app_members`/`server_settings` and `app_id` on every per-app table, T-089; v10 adds `ai_turn_traces`, T-095). Opening a DB
  with a newer version fails fast; pre-versioned (`0`) DBs migrate cleanly in one transaction.
- Feature modules (forms, analytics, …) define their own Exposed `Table`s and call
  `createTables()` / `tx {}` (Exposed is an `api` dependency for that).

## Tests

`AppStoreTest`, `MigrationV9Test`, `MigrationV10Test`, `ScreenStoreTest`, `UserStoreTest`, `ScreenChatStoreTest`, `AiLessonStoreTest`, `AiTraceStoreTest`, `AgentTokenStoreTest`, `MediaStoreTest`, `StoreDatabaseTest` (temp file per test: drafts vs. live, publish/history, `publishAll` atomicity,
rollback, multi-app isolation, v8 → v11 migrations, reopen). `server-app`'s `AdminScreensTest` covers the import + byte-identical serving.

```bash
./gradlew :server-store:test
```
