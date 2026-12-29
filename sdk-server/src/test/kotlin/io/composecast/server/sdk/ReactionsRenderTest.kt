package io.composecast.server.sdk

import io.composecast.protocol.Action
import io.composecast.protocol.ButtonVariant
import io.composecast.protocol.Particles
import io.composecast.protocol.Sound
import io.composecast.server.sdk.render.Sounds
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import io.composecast.protocol.Modifier as CcModifier

/** `modifier.sound` and `modifier.particles` (T-108, ADR 0073); how they play is checked in compat-tests. */
class ReactionsRenderTest {
    private val tap = Action.Track("tap")

    @Test
    fun `a sound is in the document once, however many components play it`() {
        val one = render(CcModifier(action = tap, sound = Sound.Pop))
        val three = render(*Array(3) { CcModifier(action = tap, sound = Sound.Pop) })
        val two = render(CcModifier(action = tap, sound = Sound.Pop), CcModifier(action = tap, sound = Sound.Error))
        val pop = one.size - render(CcModifier(action = tap)).size
        assertTrue(pop > 2_000, "$pop bytes")
        assertTrue(three.size - one.size < 1_000, "${three.size - one.size} bytes")
        assertTrue(two.size - one.size > 8_000, "${two.size - one.size} bytes")
    }

    @Test
    fun `a screen without them carries nothing of them`() {
        val plain = describe(CcModifier(action = tap))
        val confetti = describe(CcModifier(action = tap, particles = Particles.Confetti))
        assertFalse("Impulse" in plain, plain)
        assertTrue("Impulse" in confetti, confetti)
        assertFalse("reactions:touched" in plain, plain)
    }

    @Test
    fun `every sound is short and starts and ends in silence`() {
        for (sound in Sound.entries) {
            val data = Sounds.data(sound)
            assertEquals("SC", String(data, 0, 2))
            val samples = (11 until data.size step 2).map {
                (data[it].toInt() and 0xFF) or (data[it + 1].toInt() shl 8)
            }
            assertTrue(samples.size / 11_025f < 0.5f, "$sound: ${samples.size} samples")
            assertTrue(samples.first() == 0 && abs(samples.last()) < 100, "$sound")
            assertTrue(samples.maxOf { abs(it) } in 5_000..20_000, "$sound: ${samples.max()}")
        }
    }

    @Test
    fun `multiple gestures on one component prepare reactions only once`() {
        val single = describe(CcModifier(action = tap, sound = Sound.Pop, particles = Particles.Confetti))
        val multi = describe(
            CcModifier(
                action = tap,
                longPressAction = Action.Track("long"),
                doubleTapAction = Action.Track("double"),
                sound = Sound.Pop,
                particles = Particles.Confetti,
            ),
        )
        assertEquals(
            countOccurrences(single, "TouchDownModifier"),
            countOccurrences(multi, "TouchDownModifier"),
            "box with three gestures should prepare reactions once:\n$multi",
        )
        assertEquals(
            countOccurrences(single, "TouchUpModifier"),
            countOccurrences(multi, "TouchUpModifier"),
        )

        val buttonSingle = composeCast {
            screen("t") {
                button("Go", tap, modifier = CcModifier(sound = Sound.Pop, particles = Particles.Confetti))
            }
        }.get("t")!!.describe()
        val buttonMulti = composeCast {
            screen("t") {
                button(
                    "Go",
                    tap,
                    modifier = CcModifier(
                        longPressAction = Action.Track("long"),
                        doubleTapAction = Action.Track("double"),
                        sound = Sound.Pop,
                        particles = Particles.Confetti,
                    ),
                )
            }
        }.get("t")!!.describe()
        assertEquals(
            countOccurrences(buttonSingle, "TouchDownModifier"),
            countOccurrences(buttonMulti, "TouchDownModifier"),
            "button with extra gestures should prepare reactions once:\n$buttonMulti",
        )

        val expressiveSingle = composeCast {
            screen("t") {
                button(
                    "Go",
                    tap,
                    variant = ButtonVariant.Expressive,
                    modifier = CcModifier(sound = Sound.Pop, particles = Particles.Confetti),
                )
            }
        }.get("t")!!.describe()
        val expressiveMulti = composeCast {
            screen("t") {
                button(
                    "Go",
                    tap,
                    variant = ButtonVariant.Expressive,
                    modifier = CcModifier(
                        longPressAction = Action.Track("long"),
                        doubleTapAction = Action.Track("double"),
                        sound = Sound.Pop,
                        particles = Particles.Confetti,
                    ),
                )
            }
        }.get("t")!!.describe()
        assertEquals(
            countOccurrences(expressiveSingle, "TouchDownModifier"),
            countOccurrences(expressiveMulti, "TouchDownModifier"),
            "expressive button with extra gestures should prepare reactions once:\n$expressiveMulti",
        )
    }

    private fun countOccurrences(haystack: String, needle: String): Int = haystack.split(needle).size - 1

    private fun screen(vararg modifiers: CcModifier) = composeCast {
        screen("t") { modifiers.forEach { box(modifier = it) { text("card") } } }
    }.get("t")!!

    private fun render(vararg modifiers: CcModifier): ByteArray = screen(*modifiers).document!!

    private fun describe(modifier: CcModifier): String = screen(modifier).describe()
}
