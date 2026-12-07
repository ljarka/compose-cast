package io.composecast.renderer

import org.junit.runner.JUnitCore
import kotlin.system.exitProcess

/**
 * Robolectric qualifiers of the phone frame: Pixel 7 width (411 dp, 420 dpi = 1078 px) with a tall
 * virtual canvas (3200 dp = 8400 px) so scrollable screens render their full content; [Renderer]
 * crops the resulting PNG back to `max(PHONE_VIEWPORT_HEIGHT_PX, contentBottom)`.
 */
const val PHONE = "w411dp-h3200dp-normal-long-notround-any-420dpi-keyshidden-nonav"

/** Minimum preview height in pixels (Pixel 7 viewport: 914 dp × 2.625). */
const val PHONE_VIEWPORT_HEIGHT_PX = 2399

/** Starts [RenderServer] in a Robolectric sandbox; returns only if it fails to start. */
fun main() {
    System.setProperty(RenderServer.SERVE, "true")
    val result = JUnitCore().run(RenderServer::class.java)
    result.failures.forEach { System.err.println(it.trace) }
    exitProcess(1)
}
