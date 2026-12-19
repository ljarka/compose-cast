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
    readInput: (String) -> String? = { null },
    logUnknown: (String) -> Unit = { Log.w("ComposeCast", it) },
) {
    if (HapticCodec.isHaptic(name)) {
        HapticCodec.decode(name)?.let(perform)
        return
    }
    val decoded = ActionCodec.decode(name)
    if (decoded != null) {
        val action = resolveActionInputs(decoded, readInput)
        onAction(action)
        onActionValue?.invoke(action, value)
    } else {
        logUnknown("Ignoring unknown action '$name'")
    }
}

// Braces escaped: Android's ICU regex rejects a bare `}}` (the JVM, and so Robolectric, accepts it);
// unescaped, every action of every screen threw ExceptionInInitializerError on a device.
private val INPUT_PLACEHOLDER = Regex("""\{\{\s*inputs\.([A-Za-z_][A-Za-z0-9_-]*)\s*\}\}""")

/**
 * Replaces `{{inputs.<name>}}` placeholders in [action] with the current text of each named
 * `TextField` on the device (T-021, ADR 0056). Missing/unknown fields become `""`.
 */
internal fun resolveActionInputs(action: Action, readInput: (String) -> String?): Action {
    fun sub(raw: String): String =
        if ("{{" !in raw) raw else INPUT_PLACEHOLDER.replace(raw) { m -> readInput(m.groupValues[1]).orEmpty() }
    return when (action) {
        is Action.Navigate -> if (action.params.isEmpty()) {
            action
        } else {
            action.copy(params = action.params.mapValues { (_, v) -> sub(v) })
        }
        is Action.OpenUrl -> action.copy(url = sub(action.url))
        is Action.Track -> if (action.params.isEmpty()) {
            action
        } else {
            action.copy(params = action.params.mapValues { (_, v) -> sub(v) })
        }
        is Action.Custom -> action.copy(payload = sub(action.payload))
        is Action.Event -> if (action.args.isEmpty()) {
            action
        } else {
            action.copy(args = action.args.mapValues { (_, v) -> sub(v) })
        }
        Action.Reload, is Action.Toggle, is Action.Show, is Action.Hide -> action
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
