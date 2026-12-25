package io.composecast.server.sdk.render

import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.creation.Rc
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.dsl.RcFloat
import androidx.compose.remote.creation.dsl.RcInteger
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.RcText
import androidx.compose.remote.creation.dsl.RcTextFromFloatSpec
import androidx.compose.remote.creation.dsl.RcTimeAttr
import androidx.compose.remote.creation.dsl.floor
import androidx.compose.remote.creation.dsl.ifElse
import androidx.compose.remote.creation.dsl.max
import androidx.compose.remote.creation.dsl.minus
import io.composecast.protocol.Component
import io.composecast.protocol.DeviceValues
import io.composecast.protocol.DeviceValues.CountdownField
import io.composecast.protocol.DeviceValues.DateField
import io.composecast.protocol.DeviceValues.Piece
import io.composecast.protocol.PathStep
import io.composecast.protocol.ScreenDefinition
import io.composecast.protocol.ShowIf
import io.composecast.protocol.Template

/*
 * Device values (T-020, ADR 0054): text compiled into RC expressions that the player re-evaluates
 * itself (clock, countdown, window size, formatted numbers), and `modifier.showIf` conditions.
 * Nothing here needs a new request: the document is as cached as any other.
 */

private const val SECONDS_PER_MINUTE = 60f
private const val SECONDS_PER_HOUR = 3600f
private const val SECONDS_PER_DAY = 86_400f
private const val SECONDS_PER_MINUTE_INT = 60L
private const val SECONDS_PER_HOUR_INT = 3600L
private const val SECONDS_PER_DAY_INT = 86_400L
private const val MILLIS_PER_SECOND = 1000L
private const val MINUTES_PER_HOUR = 60f
private const val HOURS_PER_HALF_DAY = 12f
private const val TWO_DIGITS = 2
private const val FOUR_DIGITS = 4
private const val WINDOW_DIGITS = 5
private const val FLOAT_WHOLE_DIGITS = 7
private const val CENTURY = 100f
private const val MAX_ROUND_DIGITS = 4

/** Whole number, no padding or rounding: the values are already whole (floor-ed) or truncated on purpose. */
private val PLAIN_NUMBER = RcTextFromFloatSpec.of(
    padAfter = RcTextFromFloatSpec.PadAfter.None,
    padPre = RcTextFromFloatSpec.PadPre.None,
)

/** Zero-padded whole number: `07`. */
private val PADDED_NUMBER = RcTextFromFloatSpec.of(
    padAfter = RcTextFromFloatSpec.PadAfter.None,
    padPre = RcTextFromFloatSpec.PadPre.Zero,
)

private val ROUNDED_NUMBER = RcTextFromFloatSpec.of(
    padAfter = RcTextFromFloatSpec.PadAfter.None,
    padPre = RcTextFromFloatSpec.PadPre.None,
    options = RcTextFromFloatSpec.Options.Rounding,
)

private fun RcScope.digits(value: RcFloat, width: Int, padded: Boolean): RcText =
    createTextFromFloat(value, width, 0, if (padded) PADDED_NUMBER else PLAIN_NUMBER)

/**
 * Formats an on-device [RcFloat] according to the `round`, `number` or `plural` filter on [expression]
 * (shared by `values.*`, `host.*` and `device.*` numeric bindings).
 */
internal fun RcScope.formatRcFloat(
    value: RcFloat,
    expression: Template.Expression,
    wholeDigits: Int = FLOAT_WHOLE_DIGITS,
): RcText {
    expression.filters.lastOrNull { it.name == "plural" }?.let { return pluralText(value, it) }
    val numberFilter = expression.filters.lastOrNull { it.name == "number" }
    if (numberFilter != null) {
        val decimals = numberFilter.args.getOrNull(0)?.toIntOrNull()?.coerceIn(0, MAX_ROUND_DIGITS) ?: 0
        val separator = when (numberFilter.args.getOrNull(1)) {
            "eu" -> RcTextFromFloatSpec.Separator.PeriodComma
            "space" -> RcTextFromFloatSpec.Separator.SpaceComma
            else -> RcTextFromFloatSpec.Separator.CommaPeriod
        }
        val spec = RcTextFromFloatSpec.of(
            padAfter = if (decimals > 0) RcTextFromFloatSpec.PadAfter.Zero else RcTextFromFloatSpec.PadAfter.None,
            padPre = RcTextFromFloatSpec.PadPre.None,
            grouping = RcTextFromFloatSpec.Grouping.By3,
            separator = separator,
            options = RcTextFromFloatSpec.Options.Rounding,
        )
        return createTextFromFloat(value, wholeDigits, decimals, spec)
    }
    val round = expression.filters.lastOrNull { it.name == "round" }
        ?.args?.firstOrNull()?.toIntOrNull()?.coerceIn(0, MAX_ROUND_DIGITS) ?: 0
    return createTextFromFloat(value, wholeDigits, round, ROUNDED_NUMBER)
}

/** The text of one `{{device.*}}` expression, evaluated by the player. */
internal fun RcScope.deviceText(env: RenderEnv, expression: Template.Expression): RcText {
    val name = (expression.path.singleOrNull() as? PathStep.Key)?.name
    if (name in DeviceValues.NUMBERS) return deviceNumber(name!!, expression)
    val countdown = expression.filters.lastOrNull { it.name == "countdown" }
    val pieces = when {
        countdown != null -> DeviceValues.parseCountdownFormat(
            countdown.args.getOrNull(1) ?: DeviceValues.DEFAULT_COUNTDOWN_FORMAT,
        )
        else -> DeviceValues.parseDatePattern(
            expression.filters.lastOrNull { it.name == "date" }?.args?.single() ?: DeviceValues.DEFAULT_TIME_PATTERN,
        )
    }
    val countdownSource = countdown?.let { countdownSource(env.writer, DeviceValues.countdownTarget(it.args.first())) }
    return pieces.map { piece ->
        when (piece) {
            is Piece.Literal -> remoteText(piece.text)
            is Piece.Date -> dateField(piece.field)
            is Piece.Countdown -> checkNotNull(countdownSource).field(this, piece.field)
        }
    }.reduce { acc, text -> acc + text }
}

private fun RcScope.deviceNumber(name: String, expression: Template.Expression): RcText {
    val value = when (name) {
        DeviceValues.WINDOW_WIDTH -> windowWidth() / density()
        DeviceValues.WINDOW_HEIGHT -> windowHeight() / density()
        else -> apiLevel()
    }
    return formatRcFloat(value, expression, wholeDigits = WINDOW_DIGITS)
}

private fun RcScope.minuteOfHour(): RcFloat = minutes() - hour() * MINUTES_PER_HOUR

private fun RcScope.dateField(field: DateField): RcText = when (field) {
    DateField.Year4 -> createTextFromFloat(RcFloat(Rc.Time.YEAR), FOUR_DIGITS, 0, PLAIN_NUMBER)
    DateField.Year2 -> digits(RcFloat(Rc.Time.YEAR) % CENTURY, TWO_DIGITS, padded = true)
    DateField.Month2 -> digits(month(), TWO_DIGITS, padded = true)
    DateField.Month1 -> digits(month(), TWO_DIGITS, padded = false)
    DateField.Day2 -> digits(dayOfMonth(), TWO_DIGITS, padded = true)
    DateField.Day1 -> digits(dayOfMonth(), TWO_DIGITS, padded = false)
    DateField.Hour24Padded -> digits(hour(), TWO_DIGITS, padded = true)
    DateField.Hour24 -> digits(hour(), TWO_DIGITS, padded = false)
    // 12-hour clock: 0 and 12 show as 12.
    DateField.Hour12Padded -> digits((hour() + (HOURS_PER_HALF_DAY - 1)) % HOURS_PER_HALF_DAY + 1f, TWO_DIGITS, true)
    DateField.Hour12 -> digits((hour() + (HOURS_PER_HALF_DAY - 1)) % HOURS_PER_HALF_DAY + 1f, TWO_DIGITS, false)
    DateField.Minute -> digits(minuteOfHour(), TWO_DIGITS, padded = true)
    DateField.Second -> digits(seconds() - minuteOfHour() * SECONDS_PER_MINUTE, TWO_DIGITS, padded = true)
}

/**
 * Countdown parts computed in `global { }`.
 *
 * Targets within 32-bit Unix epoch seconds (until 2038) use exact `IntegerExpression` math over
 * `Rc.Time.INT_EPOCH_SECOND`: `IntegerExpression` is `VariableSupport` so `CoreDocument.paint`
 * evaluates it **before** `RootLayoutComponent.layout` (no frame-1 clipping) and avoids float32's
 * 194-day 1-second precision limit. Later targets fall back to `TimeAttribute` (`TIME_FROM_NOW_SEC`).
 * Both register an `ID_TIME_IN_SEC` listener so the player repaints every second from frame 1.
 */
private sealed interface CountdownSource {
    fun field(scope: RcScope, field: CountdownField): RcText

    class EpochInt(private val writer: RemoteComposeWriter, private val remainingId: Long) : CountdownSource {
        override fun field(scope: RcScope, field: CountdownField): RcText = with(scope) {
            val exprHandle = global {
                when (field) {
                    CountdownField.Days -> writer.integerExpression(
                        remainingId,
                        SECONDS_PER_DAY_INT,
                        Rc.IntegerExpression.L_DIV,
                    )
                    CountdownField.Hours -> writer.integerExpression(
                        remainingId,
                        SECONDS_PER_DAY_INT,
                        Rc.IntegerExpression.L_MOD,
                        SECONDS_PER_HOUR_INT,
                        Rc.IntegerExpression.L_DIV,
                    )
                    CountdownField.Minutes -> writer.integerExpression(
                        remainingId,
                        SECONDS_PER_HOUR_INT,
                        Rc.IntegerExpression.L_MOD,
                        SECONDS_PER_MINUTE_INT,
                        Rc.IntegerExpression.L_DIV,
                    )
                    CountdownField.Seconds -> writer.integerExpression(
                        remainingId,
                        SECONDS_PER_MINUTE_INT,
                        Rc.IntegerExpression.L_MOD,
                    )
                }
            }
            // RemoteComposeState.updateInteger mirrors every integer id into mFloatMap[id].
            val asFloat = RcFloat(Utils.asNan(exprHandle.toInt()))
            when (field) {
                CountdownField.Days -> digits(asFloat, FOUR_DIGITS, padded = false)
                CountdownField.Hours, CountdownField.Minutes, CountdownField.Seconds ->
                    digits(asFloat, TWO_DIGITS, padded = true)
            }
        }
    }

    class FloatAttr(private val remaining: RcFloat) : CountdownSource {
        override fun field(scope: RcScope, field: CountdownField): RcText = with(scope) {
            when (field) {
                CountdownField.Days -> digits(floor(remaining / SECONDS_PER_DAY), FOUR_DIGITS, padded = false)
                CountdownField.Hours ->
                    digits(floor((remaining % SECONDS_PER_DAY) / SECONDS_PER_HOUR), TWO_DIGITS, padded = true)
                CountdownField.Minutes ->
                    digits(floor((remaining % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE), TWO_DIGITS, padded = true)
                CountdownField.Seconds ->
                    digits(floor(remaining % SECONDS_PER_MINUTE), TWO_DIGITS, padded = true)
            }
        }
    }
}

private fun RcScope.countdownSource(writer: RemoteComposeWriter, targetMillis: Long): CountdownSource {
    val targetSec = targetMillis / MILLIS_PER_SECOND
    return if (targetSec in 0L..Int.MAX_VALUE.toLong()) {
        val remainingId = global {
            // Register an ID_TIME_IN_SEC listener so CoreDocument schedules 1-second repaints.
            (seconds() * 0f).flush()
            writer.integerExpression(
                targetSec,
                Rc.Time.INT_EPOCH_SECOND,
                Rc.IntegerExpression.L_SUB,
                0L,
                Rc.IntegerExpression.L_MAX,
            )
        }
        CountdownSource.EpochInt(writer, remainingId)
    } else {
        val remaining = global {
            val raw = timeAttribute(remoteLong(targetMillis), RcTimeAttr.TimeFromNowSec)
            max(raw + seconds() * 0f, 0f).flush()
        }
        CountdownSource.FloatAttr(remaining)
    }
}

/**
 * Visibility state of every distinct `modifier.showIf` in a screen: one `FloatExpression` in
 * `global { }` returning `0f` (`GONE`) or `1f` (`VISIBLE`), wrapped as an [RcInteger].
 *
 * `RemoteComposeState.updateFloat` mirrors `(int) value` into `mIntegerMap[id]` and notifies
 * listeners, so `ComponentVisibilityOperation` (and `visibility * showIf` integer products) sees
 * the evaluated result in `DATA` mode and before every layout pass (frame 1 + live resize), without
 * `ConditionalOperations` paint-order lag (docs/remote-compose.md).
 */
internal class ShowIfStates private constructor(private val entries: Map<ShowIf, RcInteger>) {
    operator fun get(showIf: ShowIf): RcInteger? = entries[showIf]

    companion object {
        val EMPTY = ShowIfStates(emptyMap())

        fun allocate(
            scope: RcScope,
            writer: RemoteComposeWriter,
            screen: ScreenDefinition,
            host: HostStates,
        ): ShowIfStates {
            val distinct = linkedSetOf<ShowIf>()

            fun walk(list: List<Component>) {
                for (c in list) {
                    c.modifier.showIf?.let { distinct += it }
                    c.childLists().forEach { (_, children) -> walk(children) }
                }
            }
            walk(screen.components)
            if (distinct.isEmpty()) return EMPTY
            val entries = linkedMapOf<ShowIf, RcInteger>()
            scope.global {
                val zero = remoteFloat(0f)
                val one = remoteFloat(1f)
                val widthDp by lazy { (windowWidth() / density()).flush() }
                val heightDp by lazy { (windowHeight() / density()).flush() }
                for (showIf in distinct) {
                    var acc: RcFloat? = null

                    fun and(flag: RcFloat) {
                        val f = flag.flush()
                        acc = acc?.let { (it * f).flush() } ?: f
                    }
                    // ifElse(cond, ifTrue, ifFalse) chooses ifTrue when cond > 0, else ifFalse:
                    // limit - value > 0  <=>  value < limit.
                    showIf.windowWidthAtLeast?.let { and(ifElse(it.toFloat() - widthDp, zero, one)) }
                    showIf.windowWidthBelow?.let { and(ifElse(it.toFloat() - widthDp, one, zero)) }
                    showIf.windowHeightAtLeast?.let { and(ifElse(it.toFloat() - heightDp, zero, one)) }
                    showIf.windowHeightBelow?.let { and(ifElse(it.toFloat() - heightDp, one, zero)) }
                    showIf.apiLevelAtLeast?.let { and(ifElse(it.toFloat() - apiLevel(), zero, one)) }
                    // T-085: a float host variable the app sets in place (USER: named, behavior 26).
                    showIf.host?.let { name ->
                        val value =
                            checkNotNull(host[name]?.rcFloat) { "showIf.host '$name' is not a float host variable" }
                        showIf.hostAtLeast?.let { and(ifElse(it - value, zero, one)) }
                        showIf.hostBelow?.let { and(ifElse(it - value, one, zero)) }
                    }
                    val rawId = Utils.idFromNan(checkNotNull(acc) { "showIf without a condition" }.toFloat())
                    entries[showIf] = rcIntegerOf(rawId, writer)
                }
            }
            return ShowIfStates(entries)
        }
    }
}

/** [value] rounded to a whole number, as on-device text. */
internal fun RcScope.roundedText(value: RcFloat): RcText =
    createTextFromFloat(value, FLOAT_WHOLE_DIGITS, 0, ROUNDED_NUMBER)
