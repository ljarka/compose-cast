package io.composecast.server.sdk.render

import androidx.compose.remote.creation.ExperimentalRemoteCreationApi
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcActionScope
import androidx.compose.remote.creation.dsl.RcCanvasScope
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcPaintStyle
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.RcSound
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.max
import androidx.compose.remote.creation.dsl.min
import androidx.compose.remote.creation.dsl.minus
import androidx.compose.remote.creation.dsl.onTouchCancel
import androidx.compose.remote.creation.dsl.onTouchDown
import androidx.compose.remote.creation.dsl.onTouchUp
import androidx.compose.remote.creation.dsl.times
import androidx.compose.remote.creation.dsl.touchPosX
import androidx.compose.remote.creation.dsl.touchPosY
import io.composecast.protocol.Component
import io.composecast.protocol.MotionNames
import io.composecast.protocol.Particles
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.Sound
import io.composecast.protocol.Modifier as CcModifier

/**
 * Sounds and particles that answer a gesture (`modifier.sound`, `modifier.particles`, ADR 0073).
 *
 * A gesture can only set values: `playSound` is no action (docs/remote-compose.md, behavior 44). So it writes the
 * current time into a value, and an `impulse` on a canvas over the whole screen starts at that time.
 */
@OptIn(ExperimentalRemoteCreationApi::class)
internal class Reactions private constructor(
    private val sounds: Map<Sound, Trigger>,
    private val confetti: Confetti?,
    private val now: RcFloat,
    private val touched: RcFloat,
) {
    private class Trigger(val sound: RcSound, val startedAt: RcFloat)

    /**
     * A player at rest draws no frames, and its clock stands still: a gesture would start in the past. A finger on
     * the component moves [touched], so there are frames, and a clock that is right, before the finger goes up.
     * A sound that is still within its time ends it here, or a quick second tap would be silent.
     */
    fun prepare(modifier: Modifier, m: CcModifier): Modifier = if (m.sound == null && m.particles == null) {
        modifier
    } else {
        modifier.onTouchDown {
            setValue(touched, 1f)
            sounds[m.sound]?.let { setValue(it.startedAt, NEVER) }
        }
            .onTouchUp { setValue(touched, 0f) }
            .onTouchCancel { setValue(touched, 0f) }
    }

    /** What a gesture on a component with [m] sets off. */
    fun start(scope: RcActionScope, m: CcModifier) {
        sounds[m.sound]?.let { scope.setValue(it.startedAt, now) }
        if (m.particles == Particles.Confetti) confetti?.start(scope, now)
    }

    /** Emits the canvas over the screen's content; it takes no touches. */
    fun render(scope: RcScope, env: RenderEnv) {
        scope.Canvas(Modifier.fillMaxSize()) {
            val frames = Frames(this)
            impulse(touched * HOLD_S, remoteFloat(NEVER)) {
                frames.keep(this)
                process { frames.keep(this) }
            }
            sounds.values.forEach { play(it, frames) }
            confetti?.render(this, env, frames)
        }
    }

    /**
     * Plays the sound on the first frame of the impulse. The impulse must see a frame after its end, or it would not
     * start again.
     */
    private fun RcCanvasScope.play(trigger: Trigger, frames: Frames) {
        impulse(remoteFloat(SOUND_IMPULSE_S), trigger.startedAt) {
            playSound(trigger.sound)
            frames.keep(this)
            process { frames.keep(this) }
        }
    }

    companion object {
        /** Seconds the first frame after a gesture may take. */
        private const val SOUND_IMPULSE_S = 1f

        /** From [NEVER] on longer than any document plays. */
        private const val HOLD_S = 1e7f

        /** Seconds, long before the document started. */
        const val NEVER = -1e6f

        fun allocate(scope: RcScope, screen: ScreenDefinition): Reactions? {
            val used = modifiers(screen.components)
            val sounds = used.mapNotNull { it.sound }.toSortedSet()
            val particles = used.any { it.particles == Particles.Confetti }
            if (sounds.isEmpty() && !particles) return null
            return scope.global {
                val motion = remoteNamedFloat(MotionNames.MOTION, 1f)
                Reactions(
                    sounds = sounds.associateWith {
                        Trigger(remoteSound(Sounds.data(it)), remoteNamedFloat("sound:${it.name}", NEVER))
                    },
                    confetti = if (particles) Confetti(this, motion) else null,
                    now = (animationTime() * 1f).flush(),
                    touched = remoteNamedFloat("reactions:touched", 0f),
                )
            }
        }

        private fun modifiers(components: List<Component>): List<CcModifier> = components.flatMap { c ->
            listOf(c.modifier) + c.childLists().flatMap { (_, children) -> modifiers(children) }
        }
    }
}

/**
 * Keeps the player drawing: it does as long as a particle loop runs, even one that draws nothing. An
 * impulse needs it twice, as its first frame does not run `process`.
 */
private class Frames(canvas: RcCanvasScope) {
    private val variable = FloatArray(1)
    private val loop = with(canvas) { createParticles(variable, listOf(remoteFloat(0f)), 1) }

    fun keep(canvas: RcCanvasScope) = canvas.particlesLoop(loop, null, listOf(RcFloat(variable[0]) * 1f)) { }
}

/**
 * Paper strips thrown up from the touched spot. The particles only keep what makes each one different; where it is
 * follows from the time since the touch, so the next touch starts all of them again.
 */
private class Confetti(scope: RcScope, private val motion: RcFloat) {
    private val startedAt = scope.remoteNamedFloat("confetti:start", Reactions.NEVER)
    private val originX = scope.remoteNamedFloat("confetti:x", 0f)
    private val originY = scope.remoteNamedFloat("confetti:y", 0f)
    private val touchX = (scope.remoteFloat(0f) + touchPosX()).flush()
    private val touchY = (scope.remoteFloat(0f) + touchPosY()).flush()

    fun start(scope: RcActionScope, now: RcFloat) {
        scope.setValue(originX, touchX)
        scope.setValue(originY, touchY)
        scope.setValue(startedAt, now)
    }

    fun render(canvas: RcCanvasScope, env: RenderEnv, frames: Frames) = with(canvas) {
        val groups = COLORS.map { Group(this) }
        impulse(DURATION_S * motion, startedAt) {
            frames.keep(this)
            process {
                val age = (animationTime() - startedAt).flush()
                val visible = min(max((remoteFloat(DURATION_S) - age) / FADE_S, 0f), 1f).flush()
                groups.forEachIndexed { i, group ->
                    paint {
                        style(RcPaintStyle.Fill)
                        COLORS[i]?.let { color(it) } ?: color(env.theme.primary)
                        alpha(visible)
                    }
                    group.render(this, age)
                }
                paint { alpha(1f) }
            }
        }
    }

    /** The strips of one color: a particle loop cannot change the paint's color per particle. */
    private inner class Group(canvas: RcCanvasScope) {
        private val variables = FloatArray(VARIABLES)
        private val particles = with(canvas) {
            createParticles(
                variables,
                listOf(
                    // dp per second sideways and up, degrees per second, dp.
                    (rand() - rand()) * SIDEWAYS,
                    rand() * (UP_MIN - UP_MAX) - UP_MIN,
                    rand() * (2 * SPIN) - SPIN,
                    rand() * SIZE_RANGE + SIZE_MIN,
                ),
                PER_COLOR,
            )
        }

        fun render(canvas: RcCanvasScope, age: RcFloat) = with(canvas) {
            val (sideways, up) = variables.map { RcFloat(it) }
            val (spin, size) = variables.drop(2).map { RcFloat(it) }
            particlesLoop(particles, null, variables.map { RcFloat(it) * 1f }) {
                val d = density()
                // The air slows the strips down sideways; gravity pulls them down.
                val x = (originX + d * sideways * age / (age * DRAG + 1f)).flush()
                val y = (originY + d * (up * age + age * age * (GRAVITY / 2f))).flush()
                val half = (d * size / 2f).flush()
                save {
                    rotate(spin * age, x, y)
                    drawRect(x - half, y - half * STRIP, x + half, y + half * STRIP)
                }
            }
        }
    }

    private companion object {
        /** `null` is the brand's primary color. */
        val COLORS = listOf(null, 0xFFFFC107.toInt(), 0xFFE91E63.toInt(), 0xFF00BCD4.toInt(), 0xFF8BC34A.toInt())
        const val PER_COLOR = 14
        const val VARIABLES = 4

        /** The player slows endless drawing down after 100 frames (behavior 41): over before that. */
        const val DURATION_S = 1.6f
        const val FADE_S = 0.4f
        const val SIDEWAYS = 380f
        const val UP_MIN = 180f
        const val UP_MAX = 620f
        const val GRAVITY = 1100f
        const val DRAG = 0.6f
        const val SPIN = 540f
        const val SIZE_MIN = 7f
        const val SIZE_RANGE = 6f

        /** Height of a strip as a part of its length. */
        const val STRIP = 0.5f
    }
}
