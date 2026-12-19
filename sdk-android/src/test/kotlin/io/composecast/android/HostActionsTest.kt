package io.composecast.android

import android.os.Build
import android.view.HapticFeedbackConstants
import io.composecast.protocol.Action
import io.composecast.protocol.Haptic
import org.junit.Test
import kotlin.test.assertEquals

/** Host action routing and haptic constant fallbacks (T-019). */
class HostActionsTest {
    @Test
    fun `haptic host actions perform haptic and are not delivered as actions`() {
        val haptics = mutableListOf<Haptic>()
        val actions = mutableListOf<Action>()
        val unknown = mutableListOf<String>()
        routeHostAction(
            name = "haptic:confirm",
            value = null,
            perform = { haptics += it },
            onAction = { actions += it },
            onActionValue = null,
            logUnknown = { unknown += it },
        )
        assertEquals(listOf(Haptic.Confirm), haptics)
        assertEquals(emptyList(), actions)
        assertEquals(emptyList(), unknown)
    }

    @Test
    fun `unknown haptic kind from a newer server is ignored silently`() {
        val haptics = mutableListOf<Haptic>()
        val actions = mutableListOf<Action>()
        val unknown = mutableListOf<String>()
        routeHostAction(
            name = "haptic:futurePulse",
            value = null,
            perform = { haptics += it },
            onAction = { actions += it },
            onActionValue = null,
            logUnknown = { unknown += it },
        )
        assertEquals(emptyList(), haptics)
        assertEquals(emptyList(), actions)
        assertEquals(emptyList(), unknown)
    }

    @Test
    fun `regular actions are decoded and delivered with their value`() {
        val actions = mutableListOf<Action>()
        val values = mutableListOf<Any?>()
        routeHostAction(
            name = "event:pin",
            value = 42,
            perform = { error("unexpected haptic $it") },
            onAction = { actions += it },
            onActionValue = { _, v -> values += v },
            logUnknown = { error("unexpected unknown $it") },
        )
        assertEquals(listOf<Action>(Action.Event("pin")), actions)
        assertEquals(listOf<Any?>(42), values)
    }

    @Test
    fun `unknown non-haptic host actions are logged and ignored`() {
        val actions = mutableListOf<Action>()
        val unknown = mutableListOf<String>()
        routeHostAction(
            name = "nonsense:123",
            value = null,
            perform = { error("unexpected haptic $it") },
            onAction = { actions += it },
            onActionValue = null,
            logUnknown = { unknown += it },
        )
        assertEquals(emptyList(), actions)
        assertEquals(listOf("Ignoring unknown action 'nonsense:123'"), unknown)
    }

    @Test
    fun `haptic constants map to native values on API 34 and fall back on older APIs`() {
        assertEquals(HapticFeedbackConstants.CONFIRM, hapticConstant(Haptic.Confirm, Build.VERSION_CODES.R))
        assertEquals(HapticFeedbackConstants.KEYBOARD_TAP, hapticConstant(Haptic.Confirm, Build.VERSION_CODES.Q))
        assertEquals(
            HapticFeedbackConstants.TOGGLE_ON,
            hapticConstant(Haptic.ToggleOn, Build.VERSION_CODES.UPSIDE_DOWN_CAKE),
        )
        assertEquals(
            HapticFeedbackConstants.CONTEXT_CLICK,
            hapticConstant(Haptic.ToggleOn, Build.VERSION_CODES.TIRAMISU),
        )
        assertEquals(
            HapticFeedbackConstants.SEGMENT_TICK,
            hapticConstant(Haptic.Tick, Build.VERSION_CODES.UPSIDE_DOWN_CAKE),
        )
        assertEquals(
            HapticFeedbackConstants.CLOCK_TICK,
            hapticConstant(Haptic.Tick, Build.VERSION_CODES.TIRAMISU),
        )
    }

    @Test
    fun `input placeholders in actions are resolved from named strings before delivery`() {
        val actions = mutableListOf<Action>()
        routeHostAction(
            name = "navigate:search?q=%7B%7Binputs.q%7D%7D&missing=%7B%7Binputs.nope%7D%7D",
            value = null,
            perform = {},
            onAction = { actions += it },
            onActionValue = null,
            readInput = { if (it == "q") "matrix" else null },
        )
        assertEquals(
            listOf<Action>(Action.Navigate("search", mapOf("q" to "matrix", "missing" to ""))),
            actions,
        )
        assertEquals(
            Action.Custom("search:matrix"),
            resolveActionInputs(Action.Custom("search:{{inputs.q}}")) { "matrix" },
        )
        assertEquals(
            Action.Event("go", mapOf("q" to "matrix")),
            resolveActionInputs(Action.Event("go", mapOf("q" to "{{inputs.q}}"))) { "matrix" },
        )
    }
}
