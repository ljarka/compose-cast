package io.composecast.protocol

import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * How a component follows the tilt of the phone ([Modifier.tilt], T-107), painted only: the layout and the
 * touch area stay where they are. Both fields give the farthest the component goes: it stays in its place when
 * the phone is held as usual and gets to 0.7 of the way at 20 degrees from there. A negative value reverses the
 * direction.
 */
@Serializable
public data class Tilt(
    /**
     * dp towards the lower edge of the phone. Components on top of each other with different shifts seem to lie
     * at different depths (parallax).
     */
    val shift: Float = 0f,
    /** Degrees around the horizontal and the vertical axis, with perspective, like a card held in the hand. */
    val turn: Float = 0f,
) {
    public companion object {
        /** Largest absolute [shift] in dp the validation accepts. */
        public const val MAX_SHIFT_DP: Float = 200f

        /** Largest absolute [turn] in degrees the validation accepts; more would show the card's edge. */
        public const val MAX_TURN_DEGREES: Float = 45f
    }
}

internal fun tiltProblems(tilt: Tilt, at: String): List<String> = buildList {
    if (!(abs(tilt.shift) <= Tilt.MAX_SHIFT_DP)) {
        add("$at.shift: must be within +-${Tilt.MAX_SHIFT_DP.toInt()} dp, was ${tilt.shift}")
    }
    if (!(abs(tilt.turn) <= Tilt.MAX_TURN_DEGREES)) {
        add("$at.turn: must be within +-${Tilt.MAX_TURN_DEGREES.toInt()} degrees, was ${tilt.turn}")
    }
}

/** The first field of [this] that the player draws through a graphics layer, or null. */
private val Modifier.layerField: String?
    get() = when {
        alpha != null -> "alpha"
        rotation != null -> "rotation"
        scale != null -> "scale"
        tilt != null && tilt.turn != 0f -> "tilt.turn"
        else -> null
    }

/**
 * The Android player (alpha26) keeps one graphics layer at a time: a second one inside it fails the drawing and
 * the user sees an error instead of the screen (docs/remote-compose.md, behavior 43).
 */
internal fun nestedLayerProblems(list: List<Component>, path: String, outer: String? = null): List<String> =
    list.flatMapIndexed { i, component ->
        val at = "$path[$i]"
        val field = component.modifier.layerField
        val problem = if (outer != null && field != null) {
            listOf(
                "$at.modifier.$field: the player cannot draw it inside $outer; " +
                    "use alpha, rotation, scale and tilt.turn on one of the two, not on both",
            )
        } else {
            emptyList()
        }
        val layer = outer ?: field?.let { "$at.modifier.$it" }
        problem + component.childLists().flatMap { (name, children) ->
            nestedLayerProblems(children, "$at.$name", layer)
        }
    }
