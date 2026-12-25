package io.composecast.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * A screen as authored: by the Kotlin DSL (`sdk-server`), by JSON files, later by the admin panel
 * (ADR 0011). This is the product's source format, independent of any renderer (ADR 0015): the
 * server turns it into a Remote Compose document; it is never sent to apps as-is.
 *
 * JSON form ([ScreenJson]): polymorphic types use the `"type"` discriminator, e.g.
 * `{"id":"main","components":[{"type":"text","text":"Hi","style":"h1"}]}`.
 */
@Serializable
public data class ScreenDefinition(
    val id: String,
    val title: String = id,
    /**
     * dp between the screen's edges and its components; JSON: a number (all sides) or
     * `{start, top, end, bottom}`. Absent = 0: the components reach the edges (owner, 2026-12-03).
     */
    val padding: Padding? = null,
    /** Query parameters the screen reads as `{{params.x}}` (T-006). */
    val params: Map<String, ParamSpec> = emptyMap(),
    /** HTTP JSON sources, by name; bound as `{{name.path}}` (T-006, ADR 0008). */
    val data: Map<String, DataSource> = emptyMap(),
    /** Opt-in: apps keep the screen current over a WebSocket (T-047, ADR 0029); null = a normal screen. */
    val live: Live? = null,
    /** Value tables for the `lookup` filter; key `"*"` is the fallback. */
    val lookups: Map<String, Map<String, String>> = emptyMap(),
    /** Words in all their plural forms, for the `plural` filter (T-103, ADR 0075). */
    val plurals: Map<String, PluralForms> = emptyMap(),
    /** Reactive on-device numeric values: written by controls (e.g. `slider`), read as `{{values.<name>}}`. */
    val values: Map<String, ScreenValue> = emptyMap(),
    /**
     * Values the **host app** owns and sets on the shown document without a refetch (T-068,
     * ADR 0042); read as `{{host.<name>}}`. The renderer declares one named RC variable each;
     * the SDK's `ComposeCastHostState` writes them.
     */
    val host: Map<String, HostVariable> = emptyMap(),
    /**
     * The native top app bar the app draws for this screen (T-086, ADR 0061); null = the default
     * (title, back arrow when possible, no actions). Never part of the RC document.
     */
    val toolbar: Toolbar? = null,
    /**
     * `false` hides the app's bottom navigation bar (`/navigation`) on this screen (T-086); unset
     * (or `true`) shows it. Nullable so that "unset" is the default, like every flag of the format.
     */
    val bottomBar: Boolean? = null,
    val components: List<Component> = emptyList(),
    /** Shown instead of [components] when a non-optional data source fails. */
    val error: List<Component> = emptyList(),
) {
    /**
     * Whether the screen depends on the request: params, data sources or `{{ }}` bindings. Such a
     * screen is rendered per request; others are rendered once at load.
     */
    val isBound: Boolean
        get() = params.isNotEmpty() || data.isNotEmpty() || Template.hasBindings(title) ||
            values.values.any { Template.hasBindings(it.default) } ||
            toolbar?.actions.orEmpty().any { item -> item.action.strings().any { Template.hasBindings(it.second) } } ||
            (components + error).any { it.hasBindings() }

    /** The app chrome sent next to the document ([Headers.SCREEN_CHROME]), T-086. */
    val chrome: ScreenChrome
        get() = ScreenChrome(toolbar ?: Toolbar(), bottomBar != false)

    /**
     * Every problem in this definition, each prefixed with a JSON-like path
     * (`components[2].action: …`); empty when valid. The only validation of screen content —
     * used by the DSL, the JSON loader and (later) the admin panel.
     */
    public fun problems(): List<String> = contentProblems() + bindingProblems()

    /**
     * Structural problems only (no template checks): for screens whose strings are already bound
     * to data, where a `{{` is just text from an API.
     */
    public fun contentProblems(): List<String> = screenContentProblems()

    /** Non-fatal accessibility/authoring warnings (surfaced in `/screens/{id}/debug`, T-016). */
    public fun warnings(): List<String> = screenWarnings()

    /** Throws [IllegalArgumentException] listing [problems], if any. */
    public fun validate() {
        val problems = problems()
        require(problems.isEmpty()) { "Screen '$id': ${problems.joinToString("; ")}" }
    }
}

/**
 * A live screen (T-047, ADR 0029): the server renders it again every [everyMs] ms (data sources
 * still respect their `cacheSeconds`) and pushes what changed to connected apps.
 */
@Serializable
public data class Live(val everyMs: Int = DEFAULT_EVERY_MS) {
    public companion object {
        public const val DEFAULT_EVERY_MS: Int = 1000
        public const val MIN_EVERY_MS: Int = 100
        public const val MAX_EVERY_MS: Int = 3_600_000
    }
}

/**
 * A reactive numeric value living on the device (no server round-trip): written by controls such as
 * [Component.Slider] or driven automatically by [animate], and read via `{{values.<name>}}` in
 * gauges, texts and KPIs. [default] is a number or a `{{...}}` server binding resolved at request time.
 */
@Serializable
public data class ScreenValue(
    val default: String = "0",
    val min: Float = 0f,
    val max: Float = 100f,
    val animate: ValueAnimation? = null,
)

/**
 * A value the host app owns (T-068, ADR 0042): declared in the screen's `host` block, read as
 * `{{host.<name>}}`, written on the device by the SDK's `ComposeCastHostState` (no refetch).
 * [default] is the value shown until the app sets one; a number type accepts a `{{binding}}`.
 */
@Serializable
public data class HostVariable(
    val type: HostType = HostType.Text,
    val default: String = "",
    /** [HostType.List] only (T-085): the text fields of every item, read as `{{<alias>.<field>}}` in a `repeat`. */
    val fields: List<String> = emptyList(),
    /** [HostType.List] only: the rows in the document (the window the app fills), 1..[HostLists.MAX_SIZE]. */
    val size: Int = 0,
)

/** Type of a [HostVariable]; decides the RC named variable and the SDK setter used. */
@Serializable
public enum class HostType {
    @SerialName("float")
    Float,

    @SerialName("text")
    Text,

    /**
     * A list of items the app owns (T-085): rows of a `repeat` over `host.<name>`, every cell a text
     * variable, so item values never reach the server. See [HostLists].
     */
    @SerialName("list")
    List,
}

/** Automatic on-device animation of a [ScreenValue] from `min` to `max` using RC `animationTime()`. */
@Serializable
public data class ValueAnimation(
    val durationMs: Int = DEFAULT_DURATION_MS,
    val mode: AnimationMode = AnimationMode.PingPong,
    val easing: AnimationEasing = AnimationEasing.EaseInOut,
) {
    public companion object {
        public const val DEFAULT_DURATION_MS: Int = 2000
        public const val MIN_DURATION_MS: Int = 100
        public const val MAX_DURATION_MS: Int = 60_000
    }
}

@Serializable
public enum class AnimationMode {
    @SerialName("once")
    Once,

    @SerialName("loop")
    Loop,

    @SerialName("pingPong")
    PingPong,
}

@Serializable
public enum class AnimationEasing {
    @SerialName("linear")
    Linear,

    @SerialName("easeInOut")
    EaseInOut,
}

/** The JSON format of [ScreenDefinition]: strict (unknown keys are errors), defaults omitted. */
public object ScreenJson {
    private val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    public fun encode(screen: ScreenDefinition): String = json.encodeToString(ScreenDefinition.serializer(), screen)

    /**
     * Decodes and validates one screen. Any problem throws [IllegalArgumentException] whose message
     * starts with [source] (e.g. the file name) and contains the JSON path.
     */
    public fun decode(text: String, source: String): ScreenDefinition {
        val screen = try {
            json.decodeFromString(ScreenDefinition.serializer(), text)
        } catch (e: SerializationException) {
            throw IllegalArgumentException("$source: ${e.message}", e)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("$source: ${e.message}", e)
        }
        val problems = screen.problems()
        require(problems.isEmpty()) { "$source: ${problems.joinToString("; ")}" }
        return screen
    }

    /** The result of [check]: [screen] when [problems] is empty. */
    public data class Checked(val screen: ScreenDefinition?, val problems: List<String>)

    /**
     * Checks [text] like [decode] without throwing (the admin editor, T-007): a JSON syntax or
     * schema error is one problem (kotlinx's message, with the JSON path); otherwise every
     * [ScreenDefinition.problems] entry.
     */
    public fun check(text: String): Checked {
        val screen = try {
            json.decodeFromString(ScreenDefinition.serializer(), text)
        } catch (e: SerializationException) {
            return Checked(null, listOf(e.message ?: "invalid JSON"))
        } catch (e: IllegalArgumentException) {
            return Checked(null, listOf(e.message ?: "invalid value"))
        }
        val problems = screen.problems()
        return Checked(screen.takeIf { problems.isEmpty() }, problems)
    }
}
