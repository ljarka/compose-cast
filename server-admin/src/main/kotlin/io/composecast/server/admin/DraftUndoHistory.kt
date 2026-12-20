package io.composecast.server.admin

import io.composecast.server.store.AppSlug
import io.ktor.server.application.ApplicationCall
import io.ktor.util.AttributeKey

/**
 * Bounded, thread-safe per-(app, screen) undo/redo stack for visual editor drafts (T-070; scoped
 * per app since T-091 so two apps with a `main` screen never collide). Kept in server memory
 * alongside the editing session (published revisions stay in SQLite); each entry pairs the screen's
 * canonical JSON with the selected [ScreenTree] node path so undoing a delete re-selects the
 * restored component.
 */
internal class DraftUndoHistory(
    private val maxEntriesPerScreen: Int = DEFAULT_MAX_ENTRIES,
    private val maxScreens: Int = DEFAULT_MAX_SCREENS,
) {
    data class Snapshot(val json: String, val node: String = "")

    private class ScreenStacks {
        val undo = ArrayDeque<Snapshot>()
        val redo = ArrayDeque<Snapshot>()
    }

    private val screens = object : LinkedHashMap<String, ScreenStacks>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ScreenStacks>) = size > maxScreens
    }

    private fun key(appId: String, screenId: String) = "$appId\u0000$screenId"

    /** Records [before] when a draft edit produces a different [afterJson]; clears redo. */
    @Synchronized
    fun record(screenId: String, before: Snapshot, afterJson: String, appId: String = AppSlug.DEFAULT) {
        if (before.json == afterJson) return
        val stacks = screens.getOrPut(key(appId, screenId)) { ScreenStacks() }
        stacks.undo.addLast(before)
        while (stacks.undo.size > maxEntriesPerScreen) stacks.undo.removeFirst()
        stacks.redo.clear()
    }

    /** Pops the previous snapshot and pushes [current] onto the redo stack, or returns null. */
    @Synchronized
    fun undo(screenId: String, current: Snapshot, appId: String = AppSlug.DEFAULT): Snapshot? {
        val stacks = screens[key(appId, screenId)] ?: return null
        val previous = stacks.undo.removeLastOrNull() ?: return null
        stacks.redo.addLast(current)
        while (stacks.redo.size > maxEntriesPerScreen) stacks.redo.removeFirst()
        return previous
    }

    /** Pops the next snapshot and pushes [current] onto the undo stack, or returns null. */
    @Synchronized
    fun redo(screenId: String, current: Snapshot, appId: String = AppSlug.DEFAULT): Snapshot? {
        val stacks = screens[key(appId, screenId)] ?: return null
        val next = stacks.redo.removeLastOrNull() ?: return null
        stacks.undo.addLast(current)
        while (stacks.undo.size > maxEntriesPerScreen) stacks.undo.removeFirst()
        return next
    }

    @Synchronized
    fun canUndo(screenId: String, appId: String = AppSlug.DEFAULT): Boolean =
        screens[key(appId, screenId)]?.undo?.isNotEmpty() == true

    @Synchronized
    fun canRedo(screenId: String, appId: String = AppSlug.DEFAULT): Boolean =
        screens[key(appId, screenId)]?.redo?.isNotEmpty() == true

    /** Drops history for [screenId] in [appId] (e.g. after publish, rollback, or draft revert). */
    @Synchronized
    fun clear(screenId: String, appId: String = AppSlug.DEFAULT) {
        screens.remove(key(appId, screenId))
    }

    /** Drops history for every screen of [appId] (when the app is deleted). */
    @Synchronized
    fun clearApp(appId: String) {
        val prefix = "$appId\u0000"
        screens.keys.removeIf { it.startsWith(prefix) }
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 20
        const val DEFAULT_MAX_SCREENS = 128
    }
}

internal val DraftUndoHistoryKey = AttributeKey<DraftUndoHistory>("composecast.draftUndoHistory")

internal val ApplicationCall.draftUndoHistory: DraftUndoHistory
    get() = application.attributes.computeIfAbsent(DraftUndoHistoryKey) { DraftUndoHistory() }
