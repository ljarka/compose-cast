@file:OptIn(ExperimentalRemoteCreationApi::class)

package io.composecast.server.sdk.render

import androidx.compose.remote.creation.ExperimentalRemoteCreationApi
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcCanvasScope
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcImage
import androidx.compose.remote.creation.dsl.RcMeshMode
import androidx.compose.remote.creation.dsl.RcRole
import androidx.compose.remote.creation.dsl.RcScene3DScope
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.RcTouchStopMode
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.max
import androidx.compose.remote.creation.dsl.min
import androidx.compose.remote.creation.dsl.remotePlatformBitmap
import androidx.compose.remote.creation.dsl.touchPosX
import io.composecast.protocol.Component
import io.composecast.protocol.Dimension
import io.composecast.protocol.NumberList
import io.composecast.protocol.Semantics
import io.composecast.protocol.hasGestureAction
import io.composecast.server.sdk.glb.GlbModel
import io.composecast.server.sdk.glb.GlbPart
import io.composecast.server.sdk.glb.GlbTexture
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan
import io.composecast.protocol.Modifier as CcModifier

// 3D models (T-105, ADR 0070): the `glb` package reads a `.glb` into triangles, this file writes them
// as a Remote Compose 3D scene (docs/remote-compose.md, "3D scenes").

/** The `.glb` urls in a component tree. */
internal fun collectModelUrls(components: List<Component>): Set<String> = buildSet {
    fun walk(list: List<Component>) {
        for (c in list) {
            if (c is Component.Model3d) add(c.url)
            c.childLists().forEach { (_, children) -> walk(children) }
        }
    }
    walk(components)
}

/** A model as the components of one document draw it. */
internal class WrittenModel(val radius: Float, val halfHeight: Float, val parts: List<WrittenPart>)

/** [meshId] is the part's own in the document; meshes and variables are numbered apart. */
internal class WrittenPart(val part: GlbPart, val meshId: Int, val texture: RcImage?)

/** The models of one document, by url. */
internal class DocumentModels(private val byUrl: Map<String, GlbModel>) {
    /** The textures by a name of their own: they share the bitmap budget with the images ([prepareDocumentImages]). */
    val textures: Map<String, EncodedImage> = byUrl.flatMap { (url, model) ->
        texturesOf(model).mapIndexed { i, texture ->
            textureName(url, i) to EncodedImage(texture.bytes, texture.width, texture.height)
        }
    }.toMap()

    /**
     * Writes every texture once, at document level, so all components with the same url share them;
     * [image] looks one up after the bitmap budget. The triangles go into each canvas that draws them
     * ([drawParts]). A data update (ADR 0029) leaves both out, because it cannot change them, and only
     * takes the ids the textures have in the full document.
     */
    fun write(
        scope: RcScope,
        writer: RemoteComposeWriter,
        dataUpdate: Boolean,
        image: (String) -> EncodedImage?,
    ): Map<String, WrittenModel> {
        if (byUrl.isEmpty()) return emptyMap()
        if (dataUpdate) {
            repeat(textures.size) { writer.nextId() }
            return byUrl.mapValues { (_, model) -> WrittenModel(model.radius, model.halfHeight, emptyList()) }
        }
        val written = linkedMapOf<String, WrittenModel>()
        var meshes = 0
        scope.global {
            byUrl.forEach { (url, model) ->
                val images = texturesOf(model).withIndex().associate { (i, texture) ->
                    texture to image(textureName(url, i))?.let { remotePlatformBitmap(it) }
                }
                val parts = model.parts.map { WrittenPart(it, ++meshes, images[it.material.texture]) }
                written[url] = WrittenModel(model.radius, model.halfHeight, parts)
            }
        }
        return written
    }

    private fun texturesOf(model: GlbModel): List<GlbTexture> =
        model.parts.mapNotNull { it.material.texture }.distinct()

    private fun textureName(url: String, index: Int) = "$url#$index"
}

/**
 * A model in its own canvas, all of it in view at every angle. It turns around its vertical axis only:
 * a drag also reaches the scrolling page around it, so a vertical one belongs to the page.
 */
internal fun RcScope.renderModel3d(env: RenderEnv, node: Component.Model3d, slot: Slot) {
    val model = env.models[node.url]
    if (model == null) {
        Text(
            node.alt.ifBlank { node.url },
            modifier = boxModel(env, node.modifier, slot),
            color = env.theme.placeholder,
            fontSize = sp(12),
        )
        return
    }
    val modifier = boxModel(
        env,
        node.modifier.forModel(node.alt),
        slot,
        defaultWidth = Dimension.Fill,
        defaultHeight = Dimension.Dp(DEFAULT_HEIGHT_DP),
        defaultRole = if (node.modifier.hasGestureAction) null else RcRole.Image,
    )
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            // Never 0, not even before the first layout: the camera divides by both.
            val w = max(componentWidth(), 1f).flush()
            val h = max(componentHeight(), 1f).flush()
            val angle = modelAngle(env, node, w, h)
            val distance = cameraDistance(model, w, h)
            val aspect = (w / h).flush()
            scene3D {
                val zero = RcFloat(0f)
                perspectiveCamera(
                    fovYRad = RcFloat(FIELD_OF_VIEW),
                    // A variable like the others, although the DSL has no RcFloat for it.
                    aspect = aspect.toFloat(),
                    near = NEAR,
                    far = FAR,
                    eye = arrayOf(zero, (distance * sin(ELEVATION)).flush(), (distance * cos(ELEVATION)).flush()),
                    center = arrayOf(zero, zero, zero),
                    up = floatArrayOf(0f, 1f, 0f),
                )
                clearDepth()
                rotate(angle, 0f, 1f, 0f)
                drawParts(model.parts)
            }
        }
    }
}

/** A model has no size of its own (`wrap` = the default size); [alt] describes it like an image's. */
private fun CcModifier.forModel(alt: String): CcModifier = copy(
    width = width.takeUnless { it == Dimension.Wrap },
    height = height.takeUnless { it == Dimension.Wrap },
    semantics = imageDescription(alt)?.let { (semantics ?: Semantics()).copy(description = it) } ?: semantics,
)

/** Radians around the vertical axis: the component's rotation plus what the finger added. */
private fun RcCanvasScope.modelAngle(env: RenderEnv, node: Component.Model3d, w: RcFloat, h: RcFloat): RcFloat {
    // A fixed angle is a constant with an id, so live data can turn the model with a data update (ADR 0029).
    val degrees = resolveValueRef(env, node.rotation) ?: remoteFloat(NumberList.single(node.rotation) ?: 0f)
    val rotation = degrees * RADIANS_PER_DEGREE
    if (node.dragToRotate == false) return rotation.flush()
    val dragged = addTouch(
        defaultValue = 0f,
        range = -MAX_DRAG_PX..MAX_DRAG_PX,
        expression = touchPosX(),
        // Stops one pixel apart: the model runs on after a flick and slows down as with `Gently`,
        // which the web player refuses outside a scroll (docs/remote-compose.md, "3D scenes").
        stopMode = RcTouchStopMode.NotchesEven,
        notches = floatArrayOf(2 * MAX_DRAG_PX),
    )
    // The model is about as wide as the shorter side, so its front follows the finger.
    return (dragged / (min(w, h) / 2f) + rotation).flush()
}

/**
 * How far the camera must be so that the cylinder the model turns in fits the canvas. The camera looks
 * down by [ELEVATION]; a point p is inside the view when the distance is at least p · (e ± u/t) (up and
 * down) and p · (e ± r/(t · aspect)) (sideways), with e the direction to the camera, u and r its up and
 * right, and t the tangent of half the field of view. The aspect is known only on the device.
 */
private fun cameraDistance(model: WrittenModel, w: RcFloat, h: RcFloat): RcFloat {
    val t = tan(FIELD_OF_VIEW / 2)
    val sin = sin(ELEVATION)
    val cos = cos(ELEVATION)
    val vertical = listOf(1 / t, -1 / t).maxOf {
        model.halfHeight * abs(sin + cos * it) + model.radius * abs(cos - sin * it)
    }
    val side = (h / w * (1 / t)).flush()
    val horizontal = (side * side + cos * cos).sqrt() * model.radius + model.halfHeight * sin
    return (max(horizontal, vertical) * MARGIN).flush()
}

/**
 * Defines and draws the meshes. At document level the Android player would take the definitions just as
 * well, but the web player runs 3D operations only inside a canvas (docs/remote-compose.md, "3D scenes").
 */
private fun RcScene3DScope.drawParts(parts: List<WrittenPart>) {
    var lit: Boolean? = null
    for (written in parts) {
        val part = written.part
        val material = part.material
        if (lit != !material.unlit) {
            lit = !material.unlit
            light(lit)
        }
        color(material.color)
        texture(written.texture)
        material(material.specular, material.shininess)
        var mode = RcMeshMode.SoftwareSmooth
        if (material.doubleSided) mode = mode or RcMeshMode.DoubleSided
        if (material.transparent) mode = mode or RcMeshMode.Transparent
        drawMesh(defineMesh(written.meshId, part.indices, part.positions, part.normals, part.uv), mode)
    }
}

/**
 * Light from the camera, from the left above and a little from the right; an unlit material shows its
 * plain colors. There is no ambient light among the three, because the web player does not know that kind:
 * without one both players add the same 0.2 of white, so a lit model looks alike in them.
 */
private fun RcScene3DScope.light(lit: Boolean) {
    clearLights()
    if (lit) {
        directionalLight(floatArrayOf(0f, -sin(ELEVATION), -cos(ELEVATION)), WHITE, CAMERA_LIGHT)
        directionalLight(floatArrayOf(0.35f, -1f, -0.7f), WHITE, KEY_LIGHT)
        directionalLight(floatArrayOf(-1f, -0.2f, -0.6f), WHITE, FILL_LIGHT)
    } else {
        ambientLight(WHITE, 1f)
    }
}

private const val DEFAULT_HEIGHT_DP = 240
private const val RADIANS_PER_DEGREE = (PI / 180).toFloat()
private const val FIELD_OF_VIEW = 30 * RADIANS_PER_DEGREE
private const val ELEVATION = 15 * RADIANS_PER_DEGREE
private const val MARGIN = 1.05f

/** The model is at most 1 in every direction and the camera never closer than 2, never farther than ~40. */
private const val NEAR = 0.1f
private const val FAR = 100f

/** Practically endless: hundreds of turns. */
private const val MAX_DRAG_PX = 100_000f
private const val WHITE = 0xFFFFFFFF.toInt()
private const val CAMERA_LIGHT = 0.3f
private const val KEY_LIGHT = 0.6f
private const val FILL_LIGHT = 0.2f
