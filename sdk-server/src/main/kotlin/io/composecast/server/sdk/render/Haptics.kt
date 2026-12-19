package io.composecast.server.sdk.render

import androidx.compose.remote.creation.dsl.RcHaptic
import io.composecast.protocol.Haptic

/**
 * The Remote Compose haptic kind of each [Haptic] (T-019). The renderer does not write
 * `performHaptic` (a `HapticFeedback` operation never runs inside a click, docs/remote-compose.md
 * behavior 37); the haptic travels as a `haptic:<kind>` host action and sdk-android performs the
 * `HapticFeedbackConstants` value the player's own table (`HapticSupport`) gives this `RcHaptic`.
 * The exhaustive `when` proves at compile time that every kind exists in the RC version we build with.
 */
internal fun Haptic.rcHaptic(): RcHaptic = when (this) {
    Haptic.Click -> RcHaptic.KeyboardTap
    Haptic.LongPress -> RcHaptic.LongPress
    Haptic.ContextClick -> RcHaptic.ContextClick
    Haptic.Confirm -> RcHaptic.Confirm
    Haptic.Reject -> RcHaptic.Reject
    Haptic.ToggleOn -> RcHaptic.ToggleOn
    Haptic.ToggleOff -> RcHaptic.ToggleOff
    Haptic.Tick -> RcHaptic.SegmentTick
    Haptic.DragStart -> RcHaptic.DragStart
}
