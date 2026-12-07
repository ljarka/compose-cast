package io.composecast.android

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.semantics.CoreSemantics
import androidx.compose.remote.player.core.RemoteDocument

/**
 * A screen fetched from the server: a decoded Remote Compose document plus its metadata.
 * Render it with [ComposeCastScreen].
 */
public class ScreenDocument internal constructor(
    public val id: String,
    public val title: String,
    /** Size of the Remote Compose document as received, in bytes. */
    public val sizeBytes: Int,
    private val rawDocument: RemoteDocument?,
    /**
     * For a live screen (T-047, ADR 0029) the server's update interval in ms: pass
     * [ComposeCastClient.liveScreen] to [ComposeCastScreen] to keep it current. Null otherwise.
     */
    public val liveEveryMs: Int? = null,
    /** Identifies the document's bytes: a live stream's first frame equal to it is skipped. */
    internal val contentHash: Int = 0,
) {
    internal val document: RemoteDocument
        get() = checkNotNull(rawDocument) { "ScreenDocument '$id' has no decoded RemoteDocument" }

    /** A data-update document (live screens): replaces only the values of the shown screen. */
    internal val isDataUpdate: Boolean get() = document.isUpdateDoc

    /**
     * Measured bounds of every visible component with a `contentDescription` in this document, in
     * root pixel coordinates and pre-order (parents before children). Empty before the document has
     * been laid out by [ComposeCastScreen].
     */
    public fun layoutNodes(): List<LayoutNodeBounds> {
        val core = rawDocument?.document ?: return emptyList()
        val root = core.rootLayoutComponent ?: return emptyList()
        val out = mutableListOf<LayoutNodeBounds>()
        collectLayoutNodes(core, root, out)
        return out
    }

    public companion object {
        /**
         * Decodes a Remote Compose document obtained some other way than [ComposeCastClient]
         * (e.g. bundled offline, cached, or generated in tests). Call off the main thread.
         */
        public fun fromBytes(id: String, title: String, bytes: ByteArray, liveEveryMs: Int? = null): ScreenDocument =
            ScreenDocument(id, title, bytes.size, RemoteDocument(bytes), liveEveryMs, bytes.contentHashCode())
    }
}

private fun collectLayoutNodes(core: CoreDocument, component: Component, out: MutableList<LayoutNodeBounds>) {
    if (!component.isVisible) return
    if (component is LayoutComponent) {
        val description = component.contentDescription(core)
        if (!description.isNullOrEmpty()) {
            val bounds = IntArray(4)
            component.getBoundsInSemanticParent(bounds, null)
            if (bounds[2] > bounds[0] && bounds[3] > bounds[1]) {
                out += LayoutNodeBounds(
                    contentDescription = description,
                    left = bounds[0],
                    top = bounds[1],
                    right = bounds[2],
                    bottom = bounds[3],
                )
            }
        }
    }
    for (op in component.list) {
        if (op is Component) collectLayoutNodes(core, op, out)
    }
}

private fun LayoutComponent.contentDescription(core: CoreDocument): String? {
    for (op in componentModifiers.list) {
        if (op is CoreSemantics && op.mContentDescriptionId != 0) {
            return core.remoteComposeState.getFromId(op.mContentDescriptionId) as? String
        }
    }
    return null
}
