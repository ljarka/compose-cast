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
import io.composecast.protocol.Dimension
import io.composecast.protocol.Gradient
import io.composecast.server.sdk.composeCast
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.graphics.Color as AndroidColor
import io.composecast.protocol.Modifier as CcModifier

/**
 * Verifies that `Modifier.gradient` resolves `{{brand.*}}` stops via `RcColor` `ColorTheme` IDs so
 * the rendered gradient switches locally when `darkTheme` changes (T-018).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = RobolectricDeviceQualifiers.Pixel7)
class GradientThemeTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `gradient modifier switches brand color stops between light and dark mode`() {
        val registry = composeCast {
            brand(
                BrandConfig(
                    name = "Test",
                    primaryColor = "#FF0000",
                    darkPrimaryColor = "#0000FF",
                    secondaryColor = "#FF0000",
                    darkSecondaryColor = "#0000FF",
                ),
            )
            screen("grad") {
                box(
                    modifier = CcModifier(
                        width = Dimension.Fill,
                        height = Dimension.Dp(200),
                        gradient = Gradient(
                            colors = listOf("{{brand.primaryColor}}", "{{brand.secondaryColor}}"),
                            angle = 0f,
                        ),
                    ),
                ) {}
            }
        }
        val rendered = registry.get("grad")!!
        val doc = ScreenDocument.fromBytes(rendered.id, rendered.title, rendered.document)
        var dark by mutableStateOf(false)
        compose.setContent {
            ComposeCastScreen(doc, Modifier.fillMaxSize(), darkTheme = dark)
        }
        compose.waitForIdle()
        val lightPixel = compose.onRoot().captureToImage().asAndroidBitmap().let { it.getPixel(it.width / 2, 100) }
        assertTrue(
            "expected red in light mode, got #${Integer.toHexString(lightPixel)}",
            AndroidColor.red(lightPixel) > 200 && AndroidColor.blue(lightPixel) < 50,
        )

        dark = true
        compose.waitForIdle()
        val darkPixel = compose.onRoot().captureToImage().asAndroidBitmap().let { it.getPixel(it.width / 2, 100) }
        assertTrue(
            "expected blue in dark mode, got #${Integer.toHexString(darkPixel)}",
            AndroidColor.blue(darkPixel) > 200 && AndroidColor.red(darkPixel) < 50,
        )
    }
}
