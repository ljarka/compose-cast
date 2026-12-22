package io.composecast.compat

import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ScreenDocument
import io.composecast.protocol.ScreenJson
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.graphics.Color as AndroidColor

/**
 * Children of a `box` wrap their width by default (owner, 2026-12-21): a text in a box with
 * `horizontalAlignment: center` is centered, and a wrap-width box in a row (a chip) does not grow
 * to the row's end and push its siblings out. The same for the texts of a `column` as wide as its content.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class BoxChildWidthTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `text in a centered box is centered horizontally`() {
        val bitmap = render(
            """{"id":"s","components":[{"type":"box","horizontalAlignment":"center","verticalAlignment":"center",
               "modifier":{"width":"fill","height":80,"background":"#FFFFFF"},
               "children":[{"type":"text","text":"MMMM","fontSize":24,"color":"#000000"}]}]}""",
        )
        val y = bitmap.height.coerceAtMost(dp(40))
        val dark = (0 until bitmap.width).filter { AndroidColor.red(bitmap.getPixel(it, y)) < 100 }
        assertTrue("no text pixels on row $y", dark.isNotEmpty())
        val center = (dark.first() + dark.last()) / 2
        assertTrue(
            "text spans ${dark.first()}..${dark.last()}, center $center, screen width ${bitmap.width}",
            kotlin.math.abs(center - bitmap.width / 2) < bitmap.width / 20,
        )
    }

    @Test
    fun `a box chip in a row leaves room for its weighted sibling`() {
        val bitmap = render(
            """{"id":"s","components":[{"type":"row","verticalAlignment":"center","modifier":{"height":48},"children":[
               {"type":"text","text":"WWWW","fontSize":20,"color":"#FF0000","modifier":{"weight":1}},
               {"type":"box","modifier":{"padding":{"start":9,"top":3,"end":9,"bottom":3},"border":{"width":1,"color":"#000000"}},
                "children":[{"type":"text","text":"ETF","fontSize":11,"color":"#000000"}]}]}]}""",
        )
        val y = dp(24)
        val red = (0 until bitmap.width).count {
            val p = bitmap.getPixel(it, y)
            AndroidColor.red(p) > 200 && AndroidColor.green(p) < 80
        }
        assertTrue("the weighted text next to the chip is not drawn", red > 0)
    }

    @Test
    fun `texts of a column in a row wrap and follow its alignment`() {
        val bitmap = render(
            """{"id":"s","components":[{"type":"row","modifier":{"width":"fill","height":60},"children":[
               {"type":"column","modifier":{"weight":1},"children":[{"type":"text","text":"WWWW","fontSize":20,"color":"#FF0000"}]},
               {"type":"column","horizontalAlignment":"end","children":[
                {"type":"text","text":"MMMMMM","fontSize":20,"color":"#0000FF"},
                {"type":"text","text":"M","fontSize":20,"color":"#00AA00"}]}]}]}""",
        )
        fun span(match: (Int) -> Boolean) = (0 until bitmap.width)
            .filter { x -> (0 until dp(60)).any { match(bitmap.getPixel(x, it)) } }
            .let { it.first()..it.last() }
        val red = span { AndroidColor.red(it) > 200 && AndroidColor.green(it) < 80 && AndroidColor.blue(it) < 80 }
        val blue = span { AndroidColor.blue(it) > 200 && AndroidColor.red(it) < 80 && AndroidColor.green(it) < 80 }
        val green =
            span { AndroidColor.green(it) in 130..200 && AndroidColor.red(it) < 60 && AndroidColor.blue(it) < 60 }
        assertTrue("red $red overlaps blue $blue", red.last < blue.first)
        assertTrue("green $green is not at the end of blue $blue", kotlin.math.abs(green.last - blue.last) <= dp(3))
    }

    private fun render(json: String): Bitmap {
        val registry = composeCast { screen(ScreenJson.decode(json, source = "test")) }
        val rendered = registry.get("s")!!
        val doc = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        compose.setContent { ComposeCastScreen(doc, Modifier.fillMaxSize()) }
        compose.waitForIdle()
        return compose.onRoot().captureToImage().asAndroidBitmap()
    }

    private fun dp(value: Int): Int = (
        value * androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            .resources.displayMetrics.density
        ).toInt()
}
