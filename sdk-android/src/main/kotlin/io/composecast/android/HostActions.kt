package io.composecast.android

import android.os.Build
import android.util.Log
import android.view.HapticFeedbackConstants
import io.composecast.protocol.Action
import io.composecast.protocol.ActionCodec
import io.composecast.protocol.Haptic
import io.composecast.protocol.HapticCodec

/**
 * The one place a document's host action name is interpreted (T-019): `haptic:<kind>` is performed
 * on the device by [perform] and never reaches the app; everything else is decoded with
 * [ActionCodec] and delivered to [onAction] / [onActionValue]. Unknown or malformed names are
 * logged (`ComposeCast`) and ignored; a haptic kind of a newer server is ignored silently.
 */
internal fun routeHostAction(
    name: String,
    value: Any?,
    perform: (Haptic) -> Unit,
    onAction: (Action) -> Unit,
    onActionValue: ((Action, Any?) -> Unit)?,
    logUnknown: (String) -> Unit = { Log.w("ComposeCast", it) },
) {
    if (HapticCodec.isHaptic(name)) {
        HapticCodec.decode(name)?.let(perform)
        return
    }
    val action = ActionCodec.decode(name)
    if (action != null) {
        onAction(action)
        onActionValue?.invoke(action, value)
    } else {
        logUnknown("Ignoring unknown action '$name'")
    }
}

/**
 * The `HapticFeedbackConstants` value for [haptic] on an Android with API level [sdkInt]: kinds
 * that need a newer API fall back to the closest older constant (the same table the Remote Compose
 * player uses, `HapticSupport`, by `RcHaptic` name).
 */
internal fun hapticConstant(haptic: Haptic, sdkInt: Int = Build.VERSION.SDK_INT): Int = when (haptic) {
    Haptic.Click -> HapticFeedbackConstants.KEYBOARD_TAP
    Haptic.LongPress -> HapticFeedbackConstants.LONG_PRESS
    Haptic.ContextClick -> HapticFeedbackConstants.CONTEXT_CLICK
    Haptic.Confirm ->
        if (sdkInt >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP
    Haptic.Reject ->
        if (sdkInt >= Build.VERSION_CODES.R) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
    Haptic.ToggleOn ->
        if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.TOGGLE_ON
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
    Haptic.ToggleOff ->
        if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.TOGGLE_OFF
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
    Haptic.Tick ->
        if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
    Haptic.DragStart ->
        if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.DRAG_START
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
}
