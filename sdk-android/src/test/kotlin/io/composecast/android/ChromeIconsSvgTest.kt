package io.composecast.android

import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import io.composecast.protocol.ChromeIcons
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals

/**
 * T-087: the admin phone preview draws the toolbar and bottom navigation in HTML with the very
 * vectors the apps use. This test turns [ComposeCastIcons] into SVG path data and checks the
 * committed `server-admin/src/main/resources/chrome-icons.json`; `RECORD_CHROME_ICONS=1` rewrites it
 * (after a Material icons upgrade or a new catalog name).
 */
class ChromeIconsSvgTest {
    @Test
    fun `the admin's chrome icons are the SDK's vectors`() {
        val file = File(System.getProperty("user.dir")).resolve("../server-admin/src/main/resources/chrome-icons.json")
        val expected = buildString {
            append("{\n")
            append(
                ChromeIcons.NAMES.joinToString(",\n") { name ->
                    val vector = requireNotNull(ComposeCastIcons.vector(name)) { name }
                    "  \"$name\": \"${svgPath(vector.root)}\""
                },
            )
            append("\n}\n")
        }
        if (System.getenv("RECORD_CHROME_ICONS") == "1") file.writeText(expected)
        assertEquals(expected, file.readText(), "Run with RECORD_CHROME_ICONS=1 to update ${file.name}")
    }

    private fun svgPath(node: VectorNode): String = when (node) {
        is VectorGroup -> node.joinToString(" ") { svgPath(it) }
        is VectorPath -> node.pathData.joinToString("") { it.svg() }
    }

    private fun Float.n(): String = if (this == toInt().toFloat()) toInt().toString() else toString()

    private fun PathNode.svg(): String = when (this) {
        PathNode.Close -> "Z"
        is PathNode.MoveTo -> "M${x.n()} ${y.n()}"
        is PathNode.RelativeMoveTo -> "m${dx.n()} ${dy.n()}"
        is PathNode.LineTo -> "L${x.n()} ${y.n()}"
        is PathNode.RelativeLineTo -> "l${dx.n()} ${dy.n()}"
        is PathNode.HorizontalTo -> "H${x.n()}"
        is PathNode.RelativeHorizontalTo -> "h${dx.n()}"
        is PathNode.VerticalTo -> "V${y.n()}"
        is PathNode.RelativeVerticalTo -> "v${dy.n()}"
        is PathNode.CurveTo -> "C${x1.n()} ${y1.n()} ${x2.n()} ${y2.n()} ${x3.n()} ${y3.n()}"
        is PathNode.RelativeCurveTo -> "c${dx1.n()} ${dy1.n()} ${dx2.n()} ${dy2.n()} ${dx3.n()} ${dy3.n()}"
        is PathNode.ReflectiveCurveTo -> "S${x1.n()} ${y1.n()} ${x2.n()} ${y2.n()}"
        is PathNode.RelativeReflectiveCurveTo -> "s${dx1.n()} ${dy1.n()} ${dx2.n()} ${dy2.n()}"
        is PathNode.QuadTo -> "Q${x1.n()} ${y1.n()} ${x2.n()} ${y2.n()}"
        is PathNode.RelativeQuadTo -> "q${dx1.n()} ${dy1.n()} ${dx2.n()} ${dy2.n()}"
        is PathNode.ReflectiveQuadTo -> "T${x.n()} ${y.n()}"
        is PathNode.RelativeReflectiveQuadTo -> "t${dx.n()} ${dy.n()}"
        is PathNode.ArcTo -> "A${horizontalEllipseRadius.n()} ${verticalEllipseRadius.n()} ${theta.n()} " +
            "${if (isMoreThanHalf) 1 else 0} ${if (isPositiveArc) 1 else 0} ${arcStartX.n()} ${arcStartY.n()}"
        is PathNode.RelativeArcTo -> "a${horizontalEllipseRadius.n()} ${verticalEllipseRadius.n()} ${theta.n()} " +
            "${if (isMoreThanHalf) 1 else 0} ${if (isPositiveArc) 1 else 0} ${arcStartDx.n()} ${arcStartDy.n()}"
    }
}
