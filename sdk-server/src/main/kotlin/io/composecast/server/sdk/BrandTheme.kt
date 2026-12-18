package io.composecast.server.sdk

import io.composecast.protocol.BrandConfig
import io.composecast.server.sdk.render.RemoteComposeRenderer

/**
 * The colors screens are really drawn with for [BrandConfig] (an unset color = the renderer's
 * default), as `#AARRGGBB` by field name (`primaryColor`, `secondaryColor`, `backgroundColor`,
 * `surfaceColor`, `textColor`, `outlineColor`): the same values `{{brand.x}}` gives custom
 * components. The Preview app's brand colors screen shows them for the fields left empty.
 */
public class BrandTheme(public val light: Map<String, String>, public val dark: Map<String, String>) {
    public companion object {
        public fun of(brand: BrandConfig?): BrandTheme {
            val renderer = RemoteComposeRenderer(brand, imageLoader = { error("no images") })
            return BrandTheme(renderer.brandColors, renderer.darkBrandColors)
        }
    }
}
