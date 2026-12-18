package io.composecast.protocol

import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * Values the device computes while playing a document (T-020, ADR 0054),
 * used in text templates under the `device` root so they never collide with server bindings:
 *
 * - `{{device.now}}` / `{{device.now | date:'HH:mm'}}` — the device's local time and date, kept
 *   current by the player (no request);
 * - `{{device.now | countdown:'2027-01-01T00:00:00Z'}}` / `…:'%dd %H:%M:%S'` — time left until an
 *   instant (ISO-8601 with an offset); the server turns it into epoch milliseconds at render time;
 * - `{{device.windowWidth | round}}`, `windowHeight` (dp) and `apiLevel` (RC document API level,
 *   currently 8 on alpha25).
 *
 * Server-side bindings (`{{weather.temp}}`) are evaluated at render time; `device` expressions are
 * left in the template and compiled by the renderer into RC expressions.
 */
public object DeviceValues {
    public const val NOW: String = "now"
    public const val WINDOW_WIDTH: String = "windowWidth"
    public const val WINDOW_HEIGHT: String = "windowHeight"
    public const val API_LEVEL: String = "apiLevel"

    /** The numeric values; the `round` and `number` filters apply to them. */
    public val NUMBERS: Set<String> = setOf(WINDOW_WIDTH, WINDOW_HEIGHT, API_LEVEL)

    /** What `{{device.now}}` shows without a `date` filter. */
    public const val DEFAULT_TIME_PATTERN: String = "HH:mm"

    /** What `countdown` shows without a format. */
    public const val DEFAULT_COUNTDOWN_FORMAT: String = "%dd %H:%M:%S"

    /** Fields of a `date` pattern (`device.now | date:'…'`), longest token first for matching. */
    public enum class DateField(public val token: String) {
        Year4("yyyy"),
        Year2("yy"),
        Month2("MM"),
        Month1("M"),
        Day2("dd"),
        Day1("d"),
        Hour24Padded("HH"),
        Hour24("H"),
        Hour12Padded("hh"),
        Hour12("h"),
        Minute("mm"),
        Second("ss"),
    }

    /** Fields of a countdown format: a `%` and one letter. */
    public enum class CountdownField(public val token: Char) {
        /** Whole days left (no padding). */
        Days('d'),

        /** Hours left after the days, `00`..`23`. */
        Hours('H'),

        /** Minutes left after the hours, `00`..`59`. */
        Minutes('M'),

        /** Seconds left after the minutes, `00`..`59`. */
        Seconds('S'),
    }

    /** One piece of a parsed pattern or format. */
    public sealed interface Piece {
        public data class Literal(val text: String) : Piece

        public data class Date(val field: DateField) : Piece

        public data class Countdown(val field: CountdownField) : Piece
    }

    private val DATE_TOKENS = DateField.entries.sortedByDescending { it.token.length }
    private const val DATE_LITERALS = ":-./, "

    /** Parses a `date` pattern: tokens of [DateField], literals `: - . / ,` and space. Throws on anything else. */
    public fun parseDatePattern(pattern: String): List<Piece> {
        require(pattern.isNotEmpty()) { "the date pattern is empty" }
        val pieces = mutableListOf<Piece>()
        var i = 0
        while (i < pattern.length) {
            val field = DATE_TOKENS.firstOrNull { pattern.startsWith(it.token, i) }
            when {
                field != null -> {
                    pieces += Piece.Date(field)
                    i += field.token.length
                }
                pattern[i] in DATE_LITERALS -> {
                    pieces += Piece.Literal(pattern[i].toString())
                    i++
                }
                else -> throw IllegalArgumentException(
                    "unsupported '${pattern[i]}' in the device date pattern '$pattern' " +
                        "(tokens: ${DATE_TOKENS.joinToString { it.token }}; literals: $DATE_LITERALS)",
                )
            }
        }
        return mergeLiterals(pieces)
    }

    /** Parses a countdown format: `%d %H %M %S` are fields, `%%` a percent sign, the rest is literal. */
    public fun parseCountdownFormat(format: String): List<Piece> {
        require(format.isNotEmpty()) { "the countdown format is empty" }
        val pieces = mutableListOf<Piece>()
        var i = 0
        while (i < format.length) {
            if (format[i] != '%') {
                pieces += Piece.Literal(format[i].toString())
                i++
                continue
            }
            val next = format.getOrNull(i + 1)
            val field = CountdownField.entries.firstOrNull { it.token == next }
            when {
                field != null -> pieces += Piece.Countdown(field)
                next == '%' -> pieces += Piece.Literal("%")
                else -> throw IllegalArgumentException(
                    "unsupported '%${next ?: ""}' in the countdown format '$format' (use %d %H %M %S or %%)",
                )
            }
            i += 2
        }
        return mergeLiterals(pieces)
    }

    /** The epoch milliseconds of [iso], an ISO-8601 date-time with an offset (`Z` or `+01:00`). */
    public fun countdownTarget(iso: String): Long = try {
        OffsetDateTime.parse(iso).toInstant().toEpochMilli()
    } catch (e: DateTimeParseException) {
        throw IllegalArgumentException(
            "countdown target '$iso' must be an ISO-8601 date-time with an offset, e.g. 2027-01-01T00:00:00Z",
            e,
        )
    }

    private fun mergeLiterals(pieces: List<Piece>): List<Piece> {
        val merged = mutableListOf<Piece>()
        for (piece in pieces) {
            val last = merged.lastOrNull()
            if (piece is Piece.Literal && last is Piece.Literal) {
                merged[merged.lastIndex] = Piece.Literal(last.text + piece.text)
            } else {
                merged += piece
            }
        }
        return merged
    }

    /**
     * Problems of one `device.*` expression: unknown value, a filter that does not fit it, a bad
     * pattern or target. Empty when fine.
     */
    internal fun problems(expression: Template.Expression, where: String): List<String> = buildList {
        val name = (expression.path.singleOrNull() as? PathStep.Key)?.name
        if (name == null || (name != NOW && name !in NUMBERS)) {
            add("$where: unknown device value (use device.$NOW, ${NUMBERS.joinToString { "device.$it" }})")
            return@buildList
        }
        if (name in NUMBERS) {
            expression.filters.filter { it.name != "round" && it.name != "number" }.forEach {
                add("$where: device.$name only supports 'round' and 'number' filters, not '${it.name}'")
            }
            return@buildList
        }
        // device.now: at most one of `date` / `countdown`.
        val formatting = expression.filters.filter { it.name == "date" || it.name == "countdown" }
        expression.filters.filter { it !in formatting }.forEach {
            add("$where: device.now only supports 'date' and 'countdown', not '${it.name}'")
        }
        if (formatting.size > 1) add("$where: use one of 'date' or 'countdown' on device.now")
        formatting.firstOrNull()?.let { filter ->
            try {
                when (filter.name) {
                    "date" -> parseDatePattern(filter.args.single())
                    else -> {
                        countdownTarget(filter.args.first())
                        filter.args.getOrNull(1)?.let { parseCountdownFormat(it) }
                    }
                }
            } catch (e: IllegalArgumentException) {
                add("$where: ${e.message}")
            }
        }
    }
}
