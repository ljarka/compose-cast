package io.composecast.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A short sound played with a component's gestures ([Modifier.sound], T-108). The server makes it from tones and
 * puts it into the document; the phone plays it like the sounds of its own interface, so it is silent when they are.
 */
@Serializable
public enum class Sound {
    /** A short tick, for a button used often. */
    @SerialName("click")
    Click,

    /** A soft rising blip, for adding or picking something. */
    @SerialName("pop")
    Pop,

    /** Two rising notes, for something done. */
    @SerialName("success")
    Success,

    /** Two low falling notes, for something that did not work. */
    @SerialName("error")
    Error,
}

/** Named values the app sets in a document, next to the host's own. */
public object MotionNames {
    /** 1, or 0 when the user turned animations off in the system settings: no particles then. */
    public const val MOTION: String = "USER:composecast.motion"
}

/** Particles thrown over the screen from the touched spot ([Modifier.particles], T-108). */
@Serializable
public enum class Particles {
    /** Paper strips that fly up, turn and fall, in the brand's and party colors. */
    @SerialName("confetti")
    Confetti,
}
