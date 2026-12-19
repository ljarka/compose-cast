# server-store — AGENTS.md

The admin database (T-007, [ADR 0016](../docs/decisions/0016-admin-storage-sqlite.md)): one SQLite
file, `$COMPOSECAST_DATA_DIR/compose-cast.db`, accessed with Exposed 1.x. Used only in **admin
mode** (`COMPOSECAST_MODE=admin`, wired in `server-app`); files mode never opens it.

## Files

| File | Purpose |
|---|---|
| `StoreDatabase.kt` | `StoreDatabase.open(file)`: connects (WAL, `busy_timeout` 5 s, `foreign_keys = ON`), runs `PRAGMA user_version` migrations (T-053); `tx {}`, `createTables()`, `ping()`, `schemaVersion()` |
| `Tables.kt` | `Documents`/`DocumentHistory` table classes, instantiated as `screens` (id, draft_json, live_json, timestamps, published_by) + `screen_history` (append-only, `screen_id`) and `components` + `component_history` (`component_id`, T-049), `app_settings` (key/value), `users` (unique email, bcrypt hash, role text), `sessions` (id = token hash, user, expiry), `agent_tokens` (T-084) |
| `ScreenStore.kt` | `list`, `get`, `live()` (what apps are served), `saveDraft`, `discardDraft`, `publish`, `publishAll` (one transaction: first-start import), `history`, `revision`, `rollback` (= publish an old revision again; keeps a pending draft); `ComponentStore` = the same over the component tables (T-049, never parses JSON either) |
| `UserStore.kt` | Admin accounts + sessions (A2): `list`, `findById`, `findByEmail`, `create`, `createIfNone` (atomic first-admin bootstrap), `updateRole`, `updatePassword` (revokes other sessions), `delete` (last-admin guard), `createSession` (records `last_login_at`), `sessionUser` (deletes an expired one), `deleteSession`, `deleteExpiredSessions`; stores bcrypt hashes and session-id hashes made by `server-admin` |
| `SettingsStore.kt` | `settings[key]` get/set; `BRAND` = the brand as `brand.json` text, `HOME_SCREEN` = screen id served for `main`, `NAVIGATION` = the bottom navigation bar as `NavigationConfig` JSON (T-086), `SCREEN_ORDER` = admin order of the Screens list (ids, one per line) |
| `ScreenChatStore.kt` | T-079: `screen_chat_turns` (screen id, user id, role `user`/`agent`/`event`, content, suggestions/problems JSON arrays, guarded-undo JSON, undone, created_at, `screen_json` = the screen the turn saved, v5; `image`/`image_mime` = a user's inspiration image, v7, T-083): `append`, `turns(screen, user)` oldest first (no image bytes), `image(screen, user, id)`, `turn(screen, user, id)`, `markUndone`; no foreign keys, `ScreenStore.delete` (screens only, via `DocumentTables.chatTurns`) and `UserStore.delete` remove the turns in their transaction |
| `AiLessonStore.kt` | T-080 (ADR 0050): `ai_lessons` (signature `type.field`, text, protocol suggestion, original problem, `pending`/`approved`, screen/turn/user, occurrences, uses, repeats, timestamps; v6): `add` (keeps the newest `maxPending` pending), `list` (approved by uses, then pending), `approved`, `get`, `find(signature)`, `approve(id, maxApproved)` (replaces the least used, returns it), `recordUse(id, repeated)` (approved only), `countOccurrence`, `delete` |
| `AgentTokenStore.kt` | T-084 (ADR 0060): `agent_tokens` (id = SHA-256 of the token, user, name, role text, display prefix, created/expires/last used; v8): `create`, `list(user)` newest first, `use(id)` (deletes an expired one, records last use at most once a minute), `revoke(user, id)`; `UserStore.delete` removes a user's tokens |
| `MediaStore.kt` | `MediaStore` over `media_assets` (id, content_type, data blob, prompt, created_at): `save`, `get`, `delete` for AI-generated images served at `/media/{id}` |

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
- Schema changes (T-053): tracked via `PRAGMA user_version` (`SCHEMA_VERSION = 7`; v2 adds `users.last_login_at`, v3 adds `media_assets`, v4 adds `screen_chat_turns`, v5 its `screen_json`, v6 adds `ai_lessons`, v7 the chat turns' `image`/`image_mime`). Opening a DB
  with a newer version fails fast; pre-versioned (`0`) DBs migrate cleanly in one transaction.
- Feature modules (forms, analytics, …) define their own Exposed `Table`s and call
  `createTables()` / `tx {}` (Exposed is an `api` dependency for that).

## Tests

`ScreenStoreTest`, `UserStoreTest`, `ScreenChatStoreTest`, `AiLessonStoreTest` (temp file per test: drafts vs. live, publish/history, `publishAll` atomicity,
rollback, reopen). `server-app`'s `AdminScreensTest` covers the import + byte-identical serving.

```bash
./gradlew :server-store:test
```
