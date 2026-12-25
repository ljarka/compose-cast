package io.composecast.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A pair of dp distances (T-019): [Modifier.translate] and [Modifier.offset], both paint only.
 * Positive `x` = towards the end, positive `y` = down.
 */
@Serializable
public data class Offset(val x: Float = 0f, val y: Float = 0f) {
    public companion object {
        /** Largest absolute distance in dp the validation accepts. */
        public const val MAX_DP: Float = 10_000f
    }
}

/**
 * Haptic feedback fired with a component's gestures ([Modifier.haptic], T-019). Every kind is one of the
 * Remote Compose player's haptic kinds (`RcHaptic`, mapped in the renderer) and becomes an Android
 * `HapticFeedbackConstants` value on the device ([wireName] is what travels, see [HapticCodec]).
 */
@Serializable
public enum class Haptic(public val wireName: String) {
    /** A light tap: `RcHaptic.KeyboardTap`, the player's own click haptic. */
    @SerialName("click")
    Click("click"),

    @SerialName("longPress")
    LongPress("longPress"),

    @SerialName("contextClick")
    ContextClick("contextClick"),

    @SerialName("confirm")
    Confirm("confirm"),

    @SerialName("reject")
    Reject("reject"),

    @SerialName("toggleOn")
    ToggleOn("toggleOn"),

    @SerialName("toggleOff")
    ToggleOff("toggleOff"),

    @SerialName("tick")
    Tick("tick"),

    @SerialName("dragStart")
    DragStart("dragStart"),
}

/**
 * Wire form of a haptic request: a Remote Compose host action named `haptic:<wireName>`, sent next
 * to the gesture's own action. It is **not** an [Action]: the SDK performs it on the device and
 * never passes it to the app. (Remote Compose's `performHaptic` writes a `HapticFeedback` operation,
 * which is not an action operation: a click runs only action operations, so it cannot fire with a
 * gesture; docs/remote-compose.md, behavior 37.)
 */
public object HapticCodec {
    private const val PREFIX = "haptic:"

    public fun encode(haptic: Haptic): String = PREFIX + haptic.wireName

    /** `null` when [raw] is not a haptic host action; an unknown kind of a newer server is `null` too. */
    public fun decode(raw: String): Haptic? =
        if (raw.startsWith(PREFIX)) Haptic.entries.firstOrNull { it.wireName == raw.substring(PREFIX.length) } else null

    /** True for every `haptic:…` name, also kinds this version does not know (they are ignored, not logged). */
    public fun isHaptic(raw: String): Boolean = raw.startsWith(PREFIX)
}

/** True when any gesture runs an action: tap, long press or double tap (T-019). */
public val Modifier.hasGestureAction: Boolean
    get() = action != null || longPressAction != null || doubleTapAction != null

/** Range checks of the visual effects (T-019), for `ScreenValidation`. */
internal fun effectProblems(m: Modifier, at: String): List<String> = buildList {
    m.alpha?.let { if (it.isNaN() || it < 0f || it > 1f) add("$at.alpha: must be in [0, 1], was $it") }
    m.rotation?.let { if (!it.isFinite()) add("$at.rotation: must be finite, was $it") }
    m.scale?.let { if (it.isNaN() || it <= 0f || it.isInfinite()) add("$at.scale: must be > 0, was $it") }
    m.zIndex?.let { if (!it.isFinite()) add("$at.zIndex: must be finite, was $it") }
    m.tilt?.let { addAll(tiltProblems(it, "$at.tilt")) }
    listOf("translate" to m.translate, "offset" to m.offset).forEach { (field, offset) ->
        offset ?: return@forEach
        if (!offset.x.isFinite() || !offset.y.isFinite() ||
            kotlin.math.abs(offset.x) > Offset.MAX_DP || kotlin.math.abs(offset.y) > Offset.MAX_DP
        ) {
            add("$at.$field: x and y must be within +-${Offset.MAX_DP.toInt()} dp, was $offset")
        }
    }
}
