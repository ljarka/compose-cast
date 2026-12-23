package io.composecast.server.sdk

import io.composecast.server.sdk.render.RemoteComposeRenderer

/** One message of a live screen's stream (T-047, ADR 0029): a Remote Compose document. */
public class LiveFrame(
    /** Full document (`setDocument`) or a data-update document; the player tells them apart by header. */
    public val document: ByteArray,
    /** True when the structure changed (or first frame): the app replaces the whole screen. */
    public val full: Boolean,
)

/**
 * The frames of one live screen for one viewer: call [next] every `live.everyMs`. The first frame
 * and every structure change send the full document; a change of data only sends a data-update
 * document; no change sends nothing. [registry] is asked on every call, so a publish, a data-dir
 * reload or a draft preview edit (a new registry) reaches open connections — always as a full
 * document: an edited text in a data update would keep its old measured width (remote-compose.md
 * behavior 20), and edits are rare compared to data ticks.
 */
public class LiveFrames(
    private val id: String,
    private val context: RenderContext,
    private val registry: () -> ScreenRegistry?,
) {
    private var last: RemoteScreen? = null
    private var lastRegistry: ScreenRegistry? = null

    /** The screen's `live.everyMs` as of the last [next]; null before the first call or for a non-live screen. */
    public val everyMs: Int? get() = last?.definition?.live?.everyMs

    /**
     * The full document of the last successful [next] (null before it): what a viewer joining a shared
     * stream starts from, before the data updates that follow (T-056).
     */
    public val document: ByteArray? get() = last?.document

    /**
     * The next frame, or null when nothing changed. Blocks while data sources are fetched.
     * @throws NoSuchElementException when the screen no longer exists
     * @throws ScreenParameterException, DataSourceException, UnsupportedClientVersionException as [ScreenRegistry.render]
     */
    public fun next(): LiveFrame? {
        val registry = registry() ?: throw NoSuchElementException("Screen '$id' not found")
        val screen = registry.render(id, context) ?: throw NoSuchElementException("Screen '$id' not found")
        val previous = last
        val edited = lastRegistry != null && lastRegistry !== registry
        last = screen
        lastRegistry = registry
        return when {
            previous == null -> LiveFrame(screen.document, full = true)
            previous.sameBytes(screen) -> null
            edited -> LiveFrame(screen.document, full = true)
            previous.structure != screen.structure -> LiveFrame(screen.document, full = true)
            else -> LiveFrame(registry.dataUpdate(screen, context), full = false)
        }
    }
}

/** Inspecting Remote Compose documents without RC types (debug endpoints, tests). */
public object Documents {
    /** The decoded operation tree, as `/screens/{id}/debug` shows it. */
    public fun describe(document: ByteArray): String = RemoteComposeRenderer.describe(document)

    /**
     * What a data update cannot change; equal for a full document and its data updates (ADR 0029),
     * except on a screen with a 3D model: its data updates leave the meshes and textures out.
     */
    public fun structure(document: ByteArray): String = RemoteComposeRenderer.structure(document)
}
