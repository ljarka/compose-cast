package io.composecast.server

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** ADR 0059: the phone preview is on by default (the image sets the URL); `COMPOSECAST_PREVIEW_RENDERER=0` turns it off. */
class PreviewRendererConfigTest {
    private fun url(vararg env: Pair<String, String>) = previewRendererUrl(mapOf(*env)::get)

    @Test
    fun `the image default is used`() {
        assertEquals(
            "http://preview-renderer:8090",
            url("COMPOSECAST_PREVIEW_RENDERER_URL" to "http://preview-renderer:8090"),
        )
    }

    @Test
    fun `zero, an empty url or no url turn it off`() {
        assertNull(
            url(
                "COMPOSECAST_PREVIEW_RENDERER_URL" to "http://preview-renderer:8090",
                "COMPOSECAST_PREVIEW_RENDERER" to "0",
            ),
        )
        assertNull(url("COMPOSECAST_PREVIEW_RENDERER_URL" to " "))
        assertNull(url())
        assertEquals(
            "http://r:1",
            url(
                "COMPOSECAST_PREVIEW_RENDERER_URL" to "http://r:1",
                "COMPOSECAST_PREVIEW_RENDERER" to "1",
            ),
        )
    }
}
