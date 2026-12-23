package io.composecast.server.demo

import io.composecast.protocol.Dimension
import io.composecast.protocol.Modifier
import io.composecast.protocol.Padding
import io.composecast.protocol.TextAlign
import io.composecast.server.sdk.RegistryBuilder

/** A small (163 KB), openly licensed model, at a fixed commit; the screen names its authors. */
private const val FOX_MODEL = "https://raw.githubusercontent.com/KhronosGroup/glTF-Sample-Assets/" +
    "6927e3f720516e33929f0361d564a2c075f4b3d2/Models/Fox/glTF-Binary/Fox.glb"

/** The demo `model3d` screen (T-105, ADR 0070): a `.glb` model turned by a finger and by a slider. */
internal fun RegistryBuilder.model3dScreen() {
    screen("model3d") {
        padding = Padding(16)
        title = "3D model"
        text(
            "RC primitives: a mesh, camera and lights in a 3D scene the player draws; a TouchExpression turns it.",
            style = "caption",
        )
        spacer(8)
        value("turn", default = 35f, min = -180f, max = 180f)
        card(spacing = 12) {
            model3d(
                FOX_MODEL,
                alt = "Low-poly fox",
                rotation = "{{values.turn}}",
                modifier = Modifier(height = Dimension.Dp(320)),
            )
            slider("turn")
            text(
                "Drag the model sideways or move the slider: {{values.turn | round}}°",
                style = "caption",
                textAlign = TextAlign.Center,
                modifier = Modifier(width = Dimension.Fill),
            )
        }
        spacer(12)
        text("One .glb file, read on the server", style = "h3")
        text("The app gets triangles and a texture in the document: no 3D library and no file to download.")
        spacer(8)
        text(
            "Model: Fox by PixelMannen (CC0), rigged by tomkranis, converted by @AsoboStudio and @scurest " +
                "(CC BY 4.0), from the Khronos glTF sample assets.",
            style = "caption",
        )
    }
}
