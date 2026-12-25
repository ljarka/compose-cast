package io.composecast.server.sdk.render

import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcCanvasScope
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcInteger
import androidx.compose.remote.creation.modifiers.RecordingModifier

// RC creation functions that alpha25 made Kotlin-`internal` and that have no public
// replacement. In the bytecode they are plain public methods (Kotlin enforces `internal`
// only at compile time), so they are looked up once by name. Checked on every RC upgrade
// (docs/playbooks/upgrade-remote-compose.md). A renamed method fails every render (theme colors are
// allocated in every document) and `RemoteComposeRendererTest` "spacing is RC spacedBy …".

/**
 * Wraps a writer color id (the `ColorTheme` op of `addThemedColor(group, …)`) in [RcColor]. The DSL
 * has no factory for an existing id, and its public `remoteThemedColor` writes another op that does
 * not switch inside `writer.root { }` (docs/remote-compose.md → Theming). [RcColor] is a value
 * class: its generated static `box-impl(int)` is the constructor.
 */
internal fun rcColorOf(id: Int): RcColor = BOX_RC_COLOR.invoke(null, id) as RcColor

/** The writer color id behind [color] (its `internal val id`; `unbox-impl` in the bytecode). */
internal fun rcColorId(color: RcColor): Int = UNBOX_RC_COLOR.invoke(color) as Int

/**
 * The DSL [Modifier] chain as the writer's [RecordingModifier] (`RcScopes.toRecordingModifier`,
 * what `Row { }` / `Column { }` do inside), for rows/columns that need `spacedBy`, which the DSL
 * does not offer (see `usesSpacedBy` in Containers.kt).
 */
internal fun recordingModifier(modifier: Modifier): RecordingModifier =
    TO_RECORDING_MODIFIER.invoke(null, modifier) as RecordingModifier

/**
 * Emits `CanvasOperations` directly inside the enclosing layout component (`Box`, `Column`, …) so
 * draw commands paint inside its clip bounds before its children without participating in wrap
 * measurement (unlike a child `Canvas(fillMaxSize)` which expands wrap-height containers).
 * `RcCanvasScopeImpl` is `internal` in alpha25, so it is constructed once by name.
 */
internal fun canvasOperations(writer: RemoteComposeWriter, block: RcCanvasScope.() -> Unit) {
    writer.startCanvasOperations()
    (NEW_CANVAS_SCOPE.newInstance(writer) as RcCanvasScope).block()
    writer.endCanvasOperations()
}

/**
 * Wraps a raw writer variable id (such as a `FloatExpression` that also updates `mIntegerMap[id]`,
 * T-020 `showIf`) in [RcInteger] with the `0x100000000L` reference tag that `integerExpression`
 * expects and `Modifier.visibility` strips with `.toInt()`.
 */
internal fun rcIntegerOf(rawId: Int, writer: RemoteComposeWriter): RcInteger =
    NEW_RC_INTEGER.newInstance(rawId.toLong() + RC_INTEGER_TAG, writer) as RcInteger

/**
 * `Modifier.graphicsLayer` by attribute ([Layer]). The public builder has no names for the rotation around the
 * horizontal and the vertical axis nor for the camera (alpha26), which `modifier.tilt` needs. Values are a
 * number or an `RcFloat`.
 */
internal fun Modifier.graphicsLayer(attributes: Map<Int, Any>): Modifier =
    GRAPHICS_LAYER.invoke(null, this, attributes) as Modifier

private const val RC_INTEGER_TAG = 0x100000000L

private val BOX_RC_COLOR = RcColor::class.java.getMethod("box-impl", Int::class.javaPrimitiveType)

private val UNBOX_RC_COLOR = RcColor::class.java.getMethod("unbox-impl")

private val NEW_RC_INTEGER = RcInteger::class.java.getDeclaredConstructor(
    Long::class.javaPrimitiveType,
    RemoteComposeWriter::class.java,
)

private val TO_RECORDING_MODIFIER = Class.forName("androidx.compose.remote.creation.dsl.RcScopes")
    .getMethod("toRecordingModifier", Modifier::class.java)

private val GRAPHICS_LAYER = Class.forName("androidx.compose.remote.creation.dsl.RcModifiers")
    .getMethod("graphicsLayer", Modifier::class.java, Map::class.java)

private val NEW_CANVAS_SCOPE = Class.forName("androidx.compose.remote.creation.dsl.RcCanvasScopeImpl")
    .getDeclaredConstructor(RemoteComposeWriter::class.java)
