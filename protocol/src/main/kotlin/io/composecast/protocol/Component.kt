package io.composecast.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/** A building block of a screen. New components: docs/playbooks/add-component.md. */
@Serializable
public sealed interface Component {
    /** Layout and decoration (T-012); every component except [Repeat] has one. */
    public val modifier: Modifier get() = Modifier.NONE

    @Serializable
    @SerialName("text")
    public data class Text(
        val text: String,
        val style: TextStyle = TextStyle.Body,
        @Serializable(with = ColorSerializer::class)
        val color: String? = null,
        val fontWeight: FontWeight? = null,
        val fontSize: Int? = null,
        val textAlign: TextAlign? = null,
        val maxLines: Int? = null,
        val overflow: TextOverflow? = null,
        val marquee: Boolean = false,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * Fetched by the server and embedded in the document (ADR 0003). Without a `modifier.height`
     * its height follows [aspectRatio] or the image's natural aspect ratio at the screen's full
     * width — inside rows give it a height or [aspectRatio] with an explicit width.
     */
    @Serializable
    @SerialName("image")
    public data class Image(
        val url: String,
        val alt: String = "",
        val contentScale: ContentScale? = null,
        val alpha: Float? = null,
        val aspectRatio: Float? = null,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /** Small image rendered with `Fit` scaling at [size] dp (default 24). */
    @Serializable
    @SerialName("icon")
    public data class Icon(
        val url: String,
        val alt: String = "",
        val size: Int = 24,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * A 3D model from a binary glTF file (`.glb`) at [url], converted on the server and drawn on the
     * device (T-105, ADR 0070). The whole model is always in view, turned by [rotation] degrees
     * around its vertical axis: a number or a binding; `{{values.x}}`/`{{host.x}}` turn it on the
     * device (a slider, an animated value). A sideways drag turns it too, unless [dragToRotate] is
     * `false`. Fills the width and is 240 dp high unless the modifier sets them.
     */
    @Serializable
    @SerialName("model3d")
    public data class Model3d(
        val url: String,
        val alt: String = "",
        @Serializable(with = NumberStringSerializer::class)
        val rotation: String = "0",
        val dragToRotate: Boolean? = null,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /** Horizontal rule of [thickness] dp (default 1). */
    @Serializable
    @SerialName("divider")
    public data class Divider(
        val thickness: Int = 1,
        @Serializable(with = ColorSerializer::class)
        val color: String? = null,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /** Vertical container with card defaults (16 dp padding, 12 dp corner radius, surface background). */
    @Serializable
    @SerialName("card")
    public data class Card(
        val children: List<Component>,
        val spacing: Int = 0,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    @Serializable
    @SerialName("button")
    public data class Button(
        val label: String,
        val action: Action,
        val variant: ButtonVariant = ButtonVariant.Filled,
        val icon: String? = null,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /** Empty space of [height] dp along the parent's direction (a width inside a row). */
    @Serializable
    @SerialName("spacer")
    public data class Spacer(val height: Int = 8, override val modifier: Modifier = Modifier.NONE) : Component

    /** Children stacked vertically, [spacing] dp apart (T-012). */
    @Serializable
    @SerialName("column")
    public data class Column(
        val children: List<Component>,
        val horizontalAlignment: Alignment = Alignment.Start,
        val verticalArrangement: Arrangement = Arrangement.Start,
        val spacing: Int = 0,
        val collapsible: Boolean = false,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /** Children side by side, [spacing] dp apart (T-012). */
    @Serializable
    @SerialName("row")
    public data class Row(
        val children: List<Component>,
        val horizontalArrangement: Arrangement = Arrangement.Start,
        val verticalAlignment: Alignment = Alignment.Start,
        val spacing: Int = 0,
        val collapsible: Boolean = false,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * [children] (2..5 buttons) sharing the width, [spacing] dp apart; the pressed one grows and
     * pushes its neighbors aside (Material 3 Expressive, after Wear `remote-material3`
     * `RemoteButtonGroup`, owner 2026-12-18). The group sets the buttons' widths.
     */
    @Serializable
    @SerialName("buttonGroup")
    public data class ButtonGroup(
        val children: List<Component>,
        val spacing: Int = 8,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /** Children stacked on top of each other (later ones above), aligned in the box (T-012). */
    @Serializable
    @SerialName("box")
    public data class Box(
        val children: List<Component>,
        val horizontalAlignment: Alignment = Alignment.Start,
        val verticalAlignment: Alignment = Alignment.Start,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /** Shows the first child that fits within the available bounds (T-015). */
    @Serializable
    @SerialName("fitBox")
    public data class FitBox(
        val children: List<Component>,
        val horizontalAlignment: Alignment = Alignment.Start,
        val verticalAlignment: Alignment = Alignment.Start,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /** Children laid out horizontally and wrapped onto new lines (T-014). */
    @Serializable
    @SerialName("flow")
    public data class Flow(
        val children: List<Component>,
        val horizontalAlignment: Alignment = Alignment.Start,
        val verticalAlignment: Alignment = Alignment.Start,
        val maxItemsInEachRow: Int? = null,
        val maxLines: Int? = null,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /** Equal-width grid of [columns] columns, [spacing] dp apart (T-014). */
    @Serializable
    @SerialName("grid")
    public data class Grid(
        val columns: Int,
        val children: List<Component>,
        val spacing: Int = 0,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * [children] side by side as pages moved with a finger; the row always comes to rest on a page
     * (T-106, ADR 0071). A page is [pageFraction] of the carousel's width (below `1` the next page
     * peeks in), pages are [spacing] dp apart, and [indicator] shows the position under them, in
     * [color] (default: the brand's primary color).
     */
    @Serializable
    @SerialName("carousel")
    public data class Carousel(
        val children: List<Component>,
        val pageFraction: Float = 1f,
        val spacing: Int = 8,
        val indicator: Boolean = true,
        @Serializable(with = ColorSerializer::class)
        val color: String? = null,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * [template] once per element of [items] (at most [limit]), each bound with the element as
     * `{{<alias>}}` and its position as `{{$index}}`; [empty] when there are none. Expanded on the
     * server before rendering (T-006).
     */
    @Serializable
    @SerialName("repeat")
    public data class Repeat(
        val items: RepeatItems,
        @SerialName("as") val alias: String = "item",
        val limit: Int? = null,
        val template: List<Component>,
        val empty: List<Component> = emptyList(),
    ) : Component

    /**
     * A section whose header toggles [content] locally on the device (`StateLayout`, no server
     * round-trip — T-008). Starts open when [expanded] is true.
     */
    @Serializable
    @SerialName("expandable")
    public data class Expandable(
        val title: String,
        val content: List<Component>,
        val expanded: Boolean = false,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * Tabbed container switching between [tabs] locally on the device via `StateLayout` (no server
     * round-trip — T-017). Optional [controls] syncs the selected tab index to a `screen.values`
     * float (`0..tabs.lastIndex`).
     */
    @Serializable
    @SerialName("tabs")
    public data class Tabs(
        val tabs: List<TabItem>,
        val selected: Int = 0,
        val controls: String? = null,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /** On-device toggle switch (`StateLayout`, no server round-trip — T-017). */
    @Serializable
    @SerialName("switch")
    public data class Switch(
        val label: String,
        val checked: Boolean = false,
        val controls: String? = null,
        @Serializable(with = ColorSerializer::class)
        val color: String? = null,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /** On-device checkbox (`StateLayout`, no server round-trip — T-017). */
    @Serializable
    @SerialName("checkbox")
    public data class Checkbox(
        val label: String,
        val checked: Boolean = false,
        val controls: String? = null,
        @Serializable(with = ColorSerializer::class)
        val color: String? = null,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /** On-device single-choice radio group (`StateLayout`, no server round-trip — T-017). */
    @Serializable
    @SerialName("radioGroup")
    public data class RadioGroup(
        val options: List<String>,
        val selected: Int = 0,
        val controls: String? = null,
        @Serializable(with = ColorSerializer::class)
        val color: String? = null,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /** On-device segmented control (`StateLayout`, no server round-trip — T-017). */
    @Serializable
    @SerialName("segmented")
    public data class Segmented(
        val options: List<String>,
        val selected: Int = 0,
        val controls: String? = null,
        @Serializable(with = ColorSerializer::class)
        val color: String? = null,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * A ring filled to [value] between [min] and [max], drawn on an RC canvas, with [label] in the
     * middle (T-047). [value] is a number or a binding (`"{{metrics.cpu}}"`); the ring animates to
     * a new value on live screens (ADR 0029). [segments] > 1 splits the ring into that many arcs with
     * gaps between them (steps of a process: "3 of 5"), each filled in turn.
     */
    @Serializable
    @SerialName("gauge")
    public data class Gauge(
        @Serializable(with = NumberStringSerializer::class)
        val value: String,
        val min: Float = 0f,
        val max: Float = 100f,
        val label: String = "",
        @Serializable(with = ColorSerializer::class)
        val color: String? = null,
        @Serializable(with = ColorSerializer::class)
        val trackColor: String? = null,
        val size: Int = 120,
        val thickness: Int = 12,
        val segments: Int = 1,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * A ring split into [segments], each an arc sized by its share (T-096): `value / total` of the
     * ring when [total] is set (sums above it share the whole ring), else `value / sum`. Values
     * are numbers or bindings; `{{values.x}}`/`{{host.x}}` ones are evaluated on the device, so the
     * ring follows a slider or stepper without a round trip. In the middle: the sum of the values
     * with [unit] when [showTotal], else [label]; [caption] below, both in [labelColor].
     * [frameColor] draws thin rings outside and inside the arcs; then [trackColor] (under the arcs)
     * is drawn only when set.
     */
    @Serializable
    @SerialName("donut")
    public data class Donut(
        val segments: List<DonutSegment>,
        val total: Float? = null,
        val showTotal: Boolean = false,
        val unit: String = "",
        val label: String = "",
        val caption: String = "",
        @Serializable(with = ColorSerializer::class)
        val labelColor: String? = null,
        @Serializable(with = ColorSerializer::class)
        val trackColor: String? = null,
        @Serializable(with = ColorSerializer::class)
        val frameColor: String? = null,
        val size: Int = 160,
        val thickness: Int = 12,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * A line through [values], full width and [height] dp high (T-047). [values] holds the numbers
     * (`"3, 5, 2, 8"`) or binds a JSON array (`"{{metrics.history}}"`); [NumberList] reads them.
     * The vertical range is [min]..[max], or the values' own range when not set.
     */
    @Serializable
    @SerialName("sparkline")
    public data class Sparkline(
        @Serializable(with = NumberListStringSerializer::class)
        val values: String,
        val min: Float? = null,
        val max: Float? = null,
        @Serializable(with = ColorSerializer::class)
        val color: String? = null,
        val height: Int = 64,
        val thickness: Int = 2,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * A horizontal bar filled to [value] between [min] and [max], drawn on an RC canvas (T-018):
     * full width and [height] dp high, rounded. [value] is a number or a binding; it animates to a
     * new value on live screens, like [Gauge] (the ring form). [segments] > 1 splits the bar into
     * that many pills with gaps between them, each filled in turn.
     */
    @Serializable
    @SerialName("progress")
    public data class Progress(
        @Serializable(with = NumberStringSerializer::class)
        val value: String,
        val min: Float = 0f,
        val max: Float = 100f,
        @Serializable(with = ColorSerializer::class)
        val color: String? = null,
        @Serializable(with = ColorSerializer::class)
        val trackColor: String? = null,
        val height: Int = 8,
        val segments: Int = 1,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * A bar or area chart of [values], full width and [height] dp high, with optional [labels]
     * below (T-018). [values] parses like [Sparkline] ([NumberList], at least 2 numbers). Use
     * [Sparkline] for a line chart.
     */
    @Serializable
    @SerialName("chart")
    public data class Chart(
        val kind: ChartKind = ChartKind.Bar,
        @Serializable(with = NumberListStringSerializer::class)
        val values: String,
        val labels: List<String> = emptyList(),
        val min: Float? = null,
        val max: Float? = null,
        @Serializable(with = ColorSerializer::class)
        val color: String? = null,
        val height: Int = 160,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * Star rating of [value] out of [max] (1..10, default 5), each star [size] dp (default 20),
     * drawn on an RC canvas (T-018). Fractional values (e.g. `"4.5"`) clip the filled star.
     */
    @Serializable
    @SerialName("rating")
    public data class Rating(
        @Serializable(with = NumberStringSerializer::class)
        val value: String,
        val max: Int = 5,
        val size: Int = 20,
        @Serializable(with = ColorSerializer::class)
        val color: String? = null,
        @Serializable(with = ColorSerializer::class)
        val trackColor: String? = null,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /** A key figure: small [label], big [value], optional [caption] below (T-047). All bindable. */
    @Serializable
    @SerialName("kpi")
    public data class Kpi(
        @Serializable(with = NumberStringSerializer::class)
        val value: String,
        val label: String = "",
        val caption: String = "",
        @Serializable(with = ColorSerializer::class)
        val color: String? = null,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * Horizontal slider drawn on an RC canvas that updates screen value [controls] locally on the
     * device via `TouchExpression` (no server round-trip). Optional [step] snaps to evenly spaced
     * notches across the value's `min..max` range with haptic ticks.
     */
    @Serializable
    @SerialName("slider")
    public data class Slider(
        val controls: String,
        val step: Float? = null,
        @Serializable(with = ColorSerializer::class)
        val color: String? = null,
        @Serializable(with = ColorSerializer::class)
        val trackColor: String? = null,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * Minus and plus buttons around a number (owner 2026-12-18): each click changes screen value [controls] by
     * [step] locally on the device, kept within the value's `min..max` (a button fades out at its
     * end of the range). [text] replaces the number in the middle (`"{{values.qty}} pcs"`).
     */
    @Serializable
    @SerialName("stepper")
    public data class Stepper(
        val controls: String,
        val step: Float = 1f,
        val text: String? = null,
        @Serializable(with = ColorSerializer::class)
        val color: String? = null,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * An editable text input backed by Remote Compose's `TextInputLayout` (T-021, ADR 0056;
     * requires RC `1.0.0-alpha25`). Its current string is stored as a named RC text variable
     * (`InputNames.variableName(name)`) so sibling text components and submit actions can bind
     * `{{inputs.<name>}}`.
     */
    @Serializable
    @SerialName("textField")
    public data class TextField(
        val name: String,
        val value: String = "",
        val placeholder: String? = null,
        val keyboard: KeyboardType = KeyboardType.Text,
        val imeAction: ImeAction = ImeAction.Done,
        val multiLine: Boolean = false,
        val maxLength: Int? = null,
        val filter: InputFilter = InputFilter.None,
        val capitalization: Capitalization = Capitalization.None,
        val autoCorrect: Boolean = false,
        val commitOnDone: Boolean = false,
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * A [ComponentDefinition] (raw RC JSON body, ADR 0033) used by id; [args] (bindable strings)
     * fill its params. [modifier] applies to a box around the body.
     */
    @Serializable
    @SerialName("custom")
    public data class Custom(
        val component: String,
        val args: Map<String, String> = emptyMap(),
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /**
     * The components of another screen of the app, put here by the server when it renders (T-109, ADR 0074).
     * [params] (bindable strings) fill that screen's `params`; it loads its own data. Its title, toolbar and padding
     * are left out. [modifier] applies to a column around its components.
     */
    @Serializable
    @SerialName("include")
    public data class Include(
        val screen: String,
        val params: Map<String, String> = emptyMap(),
        override val modifier: Modifier = Modifier.NONE,
    ) : Component

    /** The bindable string fields of this component (not of nested ones), by field path. */
    public fun strings(): List<Pair<String, String>> = when (this) {
        is Text -> listOf("text" to text)
        is Image -> listOf("url" to url, "alt" to alt)
        is Icon -> listOf("url" to url, "alt" to alt)
        is Model3d -> listOf("url" to url, "alt" to alt, "rotation" to rotation)
        is Button -> listOf("label" to label) +
            listOfNotNull(icon?.let { "icon" to it }) +
            action.strings().map { (field, value) -> "action.$field" to value }
        is Expandable -> listOf("title" to title)
        is Tabs -> tabs.mapIndexed { i, t -> "tabs[$i].label" to t.label }
        is Switch -> listOf("label" to label)
        is Checkbox -> listOf("label" to label)
        is RadioGroup -> options.mapIndexed { i, o -> "options[$i]" to o }
        is Segmented -> options.mapIndexed { i, o -> "options[$i]" to o }
        is Gauge -> listOf("value" to value, "label" to label)
        is Donut -> segments.mapIndexed { i, seg -> "segments[$i].value" to seg.value } +
            listOf("unit" to unit, "label" to label, "caption" to caption)
        is Sparkline -> listOf("values" to values)
        is Progress -> listOf("value" to value)
        is Chart -> listOf("values" to values) + labels.mapIndexed { i, label -> "labels[$i]" to label }
        is Rating -> listOf("value" to value)
        is Kpi -> listOf("value" to value, "label" to label, "caption" to caption)
        is Stepper -> listOfNotNull(text?.let { "text" to it })
        is TextField -> listOf("value" to value) + listOfNotNull(placeholder?.let { "placeholder" to it })
        // A brand color (T-081) is resolved by the renderer, like the color fields of other components.
        is Custom -> args.filterValues { BrandConfig.colorField(it) == null }.map { (k, v) -> "args.$k" to v }
        is Include -> params.map { (k, v) -> "params.$k" to v }
        is Divider, is Card, is Spacer, is Repeat, is Column, is Row, is ButtonGroup, is Box, is FitBox, is Flow,
        is Grid, is Carousel,
        is Slider,
        -> emptyList()
    } + modifier.action?.strings().orEmpty().map { (field, value) -> "modifier.action.$field" to value } +
        modifier.longPressAction?.strings().orEmpty().map { (f, v) -> "modifier.longPressAction.$f" to v } +
        modifier.doubleTapAction?.strings().orEmpty().map { (f, v) -> "modifier.doubleTapAction.$f" to v } +
        listOfNotNull(
            modifier.semantics?.description?.let { "modifier.semantics.description" to it },
            modifier.semantics?.stateDescription?.let { "modifier.semantics.stateDescription" to it },
            modifier.visibility?.id?.let { "modifier.visibility.id" to it },
        )

    /** Nested component lists by field name (`children`, `content`, `template`, `empty`). */
    public fun childLists(): List<Pair<String, List<Component>>> = when (this) {
        is Column -> listOf("children" to children)
        is Row -> listOf("children" to children)
        is ButtonGroup -> listOf("children" to children)
        is Box -> listOf("children" to children)
        is FitBox -> listOf("children" to children)
        is Card -> listOf("children" to children)
        is Flow -> listOf("children" to children)
        is Grid -> listOf("children" to children)
        is Carousel -> listOf("children" to children)
        is Expandable -> listOf("content" to content)
        is Tabs -> tabs.mapIndexed { i, t -> "tabs[$i].children" to t.children }
        is Repeat -> listOf("template" to template, "empty" to empty)
        is Text, is Image, is Icon, is Model3d, is Divider, is Button, is Spacer, is Gauge, is Donut, is Sparkline,
        is Kpi, is Progress, is Chart, is Rating, is Switch, is Checkbox, is RadioGroup, is Segmented, is Slider,
        is Stepper, is TextField, is Custom, is Include,
        -> emptyList()
    }

    /** Whether this component or a nested one contains `{{`, or it is a [Repeat]. */
    public fun hasBindings(): Boolean = this is Repeat || strings().any { Template.hasBindings(it.second) } ||
        childLists().any { (_, list) -> list.any { it.hasBindings() } }
}

/** One tab inside [Component.Tabs]: header [label] and body [children] (T-017). */
@Serializable
public data class TabItem(val label: String, val children: List<Component>)

/**
 * Numbers in a bound string, in order: `"3, 5.5, -2"`, a JSON array `"[3,5.5,-2]"` (what a bound
 * array renders to) or one number. Used by validation and the renderer (gauge, sparkline).
 */
public object NumberList {
    private val NUMBER = Regex("""-?\d+(?:\.\d+)?(?:[eE][-+]?\d+)?""")

    public fun parse(text: String): List<Float> = NUMBER.findAll(text).mapNotNull { it.value.toFloatOrNull() }.toList()

    /** The single number in [text], or null when it is not exactly one number. */
    public fun single(text: String): Float? = text.trim().toFloatOrNull()?.takeIf { it.isFinite() }
}

/**
 * Decodes [Component.Chart.values] and [Component.Sparkline.values] from either a canonical
 * comma-separated / binding string (`"120, 150, 180"`, `"{{metrics.history}}"`) or a JSON array
 * of numbers (`[120, 150, 180]`), and always encodes back as a plain string.
 */
internal object NumberListStringSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("io.composecast.protocol.NumberListString", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)

    override fun deserialize(decoder: Decoder): String {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeString()
        return when (val element = jsonDecoder.decodeJsonElement()) {
            is JsonNull -> throw SerializationException("Expected a string or array of numbers for values, got null")
            is JsonPrimitive -> element.content
            is JsonArray -> element.joinToString(", ") { item ->
                if (item is JsonPrimitive && item !is JsonNull) {
                    item.content
                } else {
                    throw SerializationException("Expected a string or array of numbers for values")
                }
            }
            else -> throw SerializationException("Expected a string or array of numbers for values")
        }
    }
}

/**
 * Decodes a field that takes a number or a binding ([Component.Model3d.rotation], the `value` of
 * [Component.Gauge], [Component.Progress], [Component.Rating], [Component.Kpi] and [DonutSegment])
 * from a JSON number (`90`) or a string (`"90"`, `"{{values.turn}}"`), and always encodes back as a
 * string. `true` and `false` are neither, so they are rejected.
 */
internal object NumberStringSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("io.composecast.protocol.NumberString", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: String) = encoder.encodeString(value)

    override fun deserialize(decoder: Decoder): String {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeString()
        val element = jsonDecoder.decodeJsonElement()
        if (element is JsonPrimitive && (element.isString || element.doubleOrNull != null)) return element.content
        throw SerializationException("Expected a number or a string, got $element")
    }
}

/** The bindable string fields of an action, by field path. */
public fun Action.strings(): List<Pair<String, String>> = when (this) {
    is Action.Navigate -> listOf("screen" to screen) + params.map { (k, v) -> "params.$k" to v }
    is Action.OpenUrl -> listOf("url" to url)
    is Action.Reload -> emptyList()
    is Action.Track -> listOf("event" to event) + params.map { (k, v) -> "params.$k" to v }
    is Action.Custom -> listOf("payload" to payload)
    is Action.Event -> listOf("name" to name) + args.map { (k, v) -> "args.$k" to v } +
        (value?.let { listOf("value" to it) } ?: emptyList())
    is Action.Toggle -> listOf("target" to target)
    is Action.Show -> listOf("target" to target)
    is Action.Hide -> listOf("target" to target)
}

/** This component with modifier [m] (a [Component.Repeat] has none and is returned as is). */
public fun Component.withModifier(m: Modifier): Component = when (this) {
    is Component.Text -> copy(modifier = m)
    is Component.Image -> copy(modifier = m)
    is Component.Icon -> copy(modifier = m)
    is Component.Model3d -> copy(modifier = m)
    is Component.Divider -> copy(modifier = m)
    is Component.Card -> copy(modifier = m)
    is Component.Button -> copy(modifier = m)
    is Component.Spacer -> copy(modifier = m)
    is Component.Column -> copy(modifier = m)
    is Component.Row -> copy(modifier = m)
    is Component.ButtonGroup -> copy(modifier = m)
    is Component.Box -> copy(modifier = m)
    is Component.FitBox -> copy(modifier = m)
    is Component.Flow -> copy(modifier = m)
    is Component.Grid -> copy(modifier = m)
    is Component.Carousel -> copy(modifier = m)
    is Component.Expandable -> copy(modifier = m)
    is Component.Tabs -> copy(modifier = m)
    is Component.Switch -> copy(modifier = m)
    is Component.Checkbox -> copy(modifier = m)
    is Component.RadioGroup -> copy(modifier = m)
    is Component.Segmented -> copy(modifier = m)
    is Component.Gauge -> copy(modifier = m)
    is Component.Donut -> copy(modifier = m)
    is Component.Sparkline -> copy(modifier = m)
    is Component.Progress -> copy(modifier = m)
    is Component.Chart -> copy(modifier = m)
    is Component.Rating -> copy(modifier = m)
    is Component.Kpi -> copy(modifier = m)
    is Component.Slider -> copy(modifier = m)
    is Component.Stepper -> copy(modifier = m)
    is Component.TextField -> copy(modifier = m)
    is Component.Custom -> copy(modifier = m)
    is Component.Include -> copy(modifier = m)
    is Component.Repeat -> this
}

/** One part of a [Component.Donut]: its [value] (a number or a binding) and [color]. */
@Serializable
public data class DonutSegment(
    @Serializable(with = NumberStringSerializer::class)
    val value: String,
    @Serializable(with = ColorSerializer::class)
    val color: String,
)
