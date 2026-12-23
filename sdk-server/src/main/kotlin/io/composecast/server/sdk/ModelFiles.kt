package io.composecast.server.sdk

import io.composecast.server.sdk.glb.GlbReader

/** Files for the `model3d` component (T-105, ADR 0070). */
public object ModelFiles {
    /** The content type of a `.glb` file (binary glTF). */
    public const val CONTENT_TYPE: String = "model/gltf-binary"
    internal const val MAGIC = "glTF"

    /** Whether [bytes] are, or begin like, a `.glb` file. */
    public fun isGlb(bytes: ByteArray): Boolean =
        bytes.size >= MAGIC.length && String(bytes, 0, MAGIC.length, Charsets.ISO_8859_1) == MAGIC

    /** Why a screen cannot show the `.glb` file [bytes], in words for its author; null when it can. */
    public fun problem(bytes: ByteArray): String? = try {
        GlbReader.read(bytes)
        null
    } catch (e: IllegalArgumentException) {
        e.message
    } catch (e: Exception) {
        "the .glb file is damaged (${e.message})"
    }
}
