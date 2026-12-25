package io.composecast.compat

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.composecast.android.ComposeCastScreen
import io.composecast.android.ScreenDocument
import io.composecast.protocol.BrandConfig
import io.composecast.protocol.ComponentDefinition
import io.composecast.protocol.ComponentDesign
import io.composecast.protocol.ComponentJson
import io.composecast.protocol.ComponentParam
import io.composecast.protocol.ComponentParamType
import io.composecast.protocol.DesignAnchor
import io.composecast.protocol.DesignElement
import io.composecast.protocol.DesignElementType
import io.composecast.server.sdk.CustomComponents
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Verifies that custom components switch colors locally on `player.setTheme(LIGHT / DARK)` for
 * explicit `darkFill` overrides, `{{brand.*}}` tokens and brand colors passed as args (via
 * `$colors.*` + `addThemedColor`).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class CustomComponentThemeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `designed custom component switches fill and brand colors between light and dark mode`() {
        val definition = ComponentJson.decode(
            ComponentJson.encode(
                ComponentDefinition(
                    id = "themed-box",
                    params = mapOf("accent" to ComponentParam(ComponentParamType.Color, default = "#FFFFFF00")),
                    rcVersion = CustomComponents.RC_VERSION,
                    design = ComponentDesign(
                        width = 360f,
                        height = 300f,
                        elements = listOf(
                            DesignElement(
                                id = "explicit",
                                type = DesignElementType.Rect,
                                x = 0f,
                                y = 0f,
                                w = 360f,
                                h = 100f,
                                anchor = DesignAnchor.Stretch,
                                fill = "#FFFF0000",
                                darkFill = "#FF0000FF",
                            ),
                            DesignElement(
                                id = "brandBox",
                                type = DesignElementType.Rect,
                                x = 0f,
                                y = 100f,
                                w = 360f,
                                h = 100f,
                                anchor = DesignAnchor.Stretch,
                                fill = "{{brand.surfaceColor}}",
                            ),
                            DesignElement(
                                id = "argBox",
                                type = DesignElementType.Rect,
                                x = 0f,
                                y = 200f,
                                w = 360f,
                                h = 100f,
                                anchor = DesignAnchor.Stretch,
                                fill = "{{params.accent}}",
                            ),
                        ),
                    ),
                ),
            ),
            "test",
        )
        val registry = composeCast {
            brand(
                BrandConfig(
                    name = "Test",
                    primaryColor = "#FF3B5BDB",
                    darkPrimaryColor = "#FF99AAFF",
                    secondaryColor = "#03DAC6",
                    surfaceColor = "#FF00FF00",
                    darkSurfaceColor = "#FF223344",
                ),
            )
            component(definition)
            screen("s") { custom("themed-box", mapOf("accent" to "{{brand.primaryColor}}")) }
        }
        val rendered = registry.get("s")!!
        val document = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)

        var dark by mutableStateOf(false)
        compose.setContent { ComposeCastScreen(document, Modifier.fillMaxSize(), darkTheme = dark) }
        compose.waitForIdle()
        val lightBmp = compose.onRoot().captureToImage().asAndroidBitmap()
        val density = compose.density.density
        val cx = lightBmp.width / 2
        // Top box (~16dp screen padding + 50dp = 66dp); then ~16dp + 150dp = 166dp and ~16dp + 250dp = 266dp.
        val topY = (66f * density).toInt()
        val bottomY = (166f * density).toInt()
        val argY = (266f * density).toInt()

        assertEquals(0xFFFF0000.toInt(), lightBmp.getPixel(cx, topY))
        assertEquals(0xFF00FF00.toInt(), lightBmp.getPixel(cx, bottomY))
        assertEquals(0xFF3B5BDB.toInt(), lightBmp.getPixel(cx, argY))

        dark = true
        compose.waitForIdle()
        val darkBmp = compose.onRoot().captureToImage().asAndroidBitmap()

        assertEquals(0xFF0000FF.toInt(), darkBmp.getPixel(cx, topY))
        assertEquals(0xFF223344.toInt(), darkBmp.getPixel(cx, bottomY))
        assertEquals(0xFF99AAFF.toInt(), darkBmp.getPixel(cx, argY))
    }
}
