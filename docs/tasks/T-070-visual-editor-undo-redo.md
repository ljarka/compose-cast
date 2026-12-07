# T-070 — Undo / Redo for visual edits & delete safety

Status: done (2026-12-07) · Roadmap: C3 follow-up (owner 2026-12-07) · Depends on: T-029, ADR 0028 · Module: server-admin

## Goal
Give the `/admin` screen visual editor a per-screen draft Undo/Redo stack (last 20 snapshots) with toolbar buttons (`Undo` / `Redo`), keyboard shortcuts (`Ctrl+Z` / `Cmd+Z`, `Ctrl+Shift+Z` / `Cmd+Shift+Z`, `Ctrl+Y`), and confirmation before deleting components, data sources, or screen values.

## Why
`designer.js` already has undo/redo and `screen-ai.js` has 1-step AI undo, but the main screen visual editor (`visual.ftl`) mutates the draft immediately on every property edit, drag-and-drop move, or `Delete` click with no undo and no confirmation. A server-side per-screen undo/redo stack (matching ADR 0028's server-state model) makes visual editing safe and forgiving without adding client-side state duplication.

## Design
1. **`DraftUndoHistory` (`server-admin`):**
   - Thread-safe, bounded in-memory per-screen undo/redo stacks (up to 20 snapshots per screen, LRU 128 screens), stored on the Ktor application via `DraftUndoHistoryKey`.
   - Each snapshot stores `(json, node)` so Undo/Redo restores both the draft JSON and the selection path (falling back to `""` if the path no longer exists).
   - Recorded on every valid draft mutation in `VisualPages.saveOrShow`, `ScreenPages` JSON save, and `ScreenAiPages` AI apply (no-op saves where JSON did not change are ignored).
   - Cleared on `publish`, `rollback`, and `draft/revert` so post-publish state starts clean.
   - If undoing/redoing returns to the exact `liveJson`, `screens.discardDraft(id)` is called so the `draft` badge clears cleanly.
2. **Routes (`VisualPages.kt`):**
   - `POST /admin/screens/{id}/visual/undo?node=...` and `POST /admin/screens/{id}/visual/redo?node=...` (behind `loggedIn {}`, so viewers get 403 automatically).
   - Autosave (`Accept: application/json`) returns `X-Composecast-Can-Undo` and `X-Composecast-Can-Redo` headers so the toolbar buttons update without a reload.
3. **UI & Delete safety (`visual.ftl`):**
   - Toolbar `Undo` / `Redo` buttons (disabled when stack is empty).
   - Global `Ctrl+Z` / `Cmd+Z` and `Ctrl+Shift+Z` / `Cmd+Shift+Z` / `Ctrl+Y` shortcuts when focus is outside form inputs / CodeMirror.
   - Confirmation prompt (`data-confirm`) on Delete component / Delete data source / Delete value buttons, reminding the editor that deletions can also be undone.

## Acceptance criteria
- Unit tests cover `DraftUndoHistory` (push, undo, redo, branch clearing redo, capacity cap, no-op ignored, clear) and HTTP routes (`/visual/undo`, `/visual/redo`, viewer 403, autosave headers, clearing on publish/revert, restoring live clears draft).
- Playwright E2E test deletes a component (accepting confirmation), clicks Undo to restore it, presses `Ctrl+Shift+Z` to redo, and presses `Ctrl+Z` to undo again.
- `./scripts/verify.sh` and `./gradlew :server-admin:playwrightTest` are green.

## Docs to update
`docs/admin-editor.md`, `server-admin/AGENTS.md`, `docs/history.md`, `docs/tasks/README.md`, `docs/STATUS.md`.
