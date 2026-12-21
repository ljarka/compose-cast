package io.composecast.android

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.SystemClock
import androidx.compose.remote.core.operations.NamedVariable
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.Container
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.semantics.CoreSemantics
import androidx.compose.remote.player.core.RemoteDocument
import io.composecast.protocol.ScreenChrome
import java.time.Clock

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
    /** Base server URL for resolving relative client-loaded image paths like `/media/…` (ADR 0049). */
    internal val imageBaseUrl: String? = null,
) {
    /**
     * What the app draws around this screen (T-086, ADR 0061): its native top app bar and whether the
     * bottom navigation bar shows. From [ComposeCastClient.getScreen]; [ScreenChrome.DEFAULT] otherwise.
     */
    public var chrome: ScreenChrome = ScreenChrome.DEFAULT
        internal set

    internal val document: RemoteDocument
        get() = checkNotNull(rawDocument) { "ScreenDocument '$id' has no decoded RemoteDocument" }

    /** Whether [other] shows the same: document, title and chrome. */
    internal fun sameAs(other: ScreenDocument?): Boolean =
        other != null && contentHash == other.contentHash && title == other.title && chrome == other.chrome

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

    /** Named `USER:image:<url>` bitmaps declared in this document for client-side loading (ADR 0049). */
    internal fun clientImages(): List<ClientImage> {
        val core = rawDocument?.document ?: return emptyList()
        val seen = linkedMapOf<String, ClientImage>()
        collectClientImages(core.operations, seen)
        return seen.values.toList()
    }

    public companion object {
        /**
         * Decodes a Remote Compose document obtained some other way than [ComposeCastClient]
         * (e.g. bundled offline, cached, or generated in tests). Call off the main thread.
         * Pass [imageBaseUrl] when the document uses client-loaded images with relative URLs,
         * and [clock] to pin the player's time source (e.g. deterministic screenshots/tests).
         */
        public fun fromBytes(
            id: String,
            title: String,
            bytes: ByteArray,
            liveEveryMs: Int? = null,
            imageBaseUrl: String? = null,
            clock: Clock? = null,
        ): ScreenDocument = ScreenDocument(
            id = id,
            title = title,
            sizeBytes = bytes.size,
            rawDocument = if (clock != null) {
                RemoteDocument(bytes.inputStream(), SystemClock(clock))
            } else {
                RemoteDocument(bytes)
            },
            liveEveryMs = liveEveryMs,
            contentHash = bytes.contentHashCode(),
            imageBaseUrl = imageBaseUrl,
        )
    }
}

/** A named `USER:image:<url>` bitmap declared in a document for client-side loading (ADR 0049). */
internal data class ClientImage(val name: String, val url: String)

private const val USER_PREFIX = "USER:"
private const val CLIENT_IMAGE_PREFIX = "USER:image:"

private fun collectClientImages(ops: List<Operation>, seen: MutableMap<String, ClientImage>) {
    for (op in ops) {
        if (op is NamedVariable &&
            op.mVarType == NamedVariable.IMAGE_TYPE &&
            op.mVarName.startsWith(CLIENT_IMAGE_PREFIX)
        ) {
            val url = op.mVarName.removePrefix(CLIENT_IMAGE_PREFIX)
            val name = op.mVarName.removePrefix(USER_PREFIX)
            seen.putIfAbsent(name, ClientImage(name = name, url = url))
        }
        if (op is Container) collectClientImages(op.list, seen)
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
