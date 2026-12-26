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
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Layout and decoration of any component (T-012, ADR 0020). All fields are optional; an empty
 * modifier changes nothing. The box model is fixed, not ordered like Compose modifiers:
 * the size ([width]/[height]/[weight]) includes [padding]; [background], [border] and the clip
 * ([cornerRadius]/[shape]) cover the whole size; [padding] insets the content; [action] makes the
 * whole size tappable. There is no margin: use the parent's `spacing` or padding.
 */
@Serializable
public data class Modifier(
    /** dp; JSON: a number (all sides) or `{start, top, end, bottom}`. */
    val padding: Padding? = null,
    /** dp, `"fill"` or `"wrap"`; default: fill in a column, wrap in a row. */
    val width: Dimension? = null,
    val height: Dimension? = null,
    /** Share of the free space along a row's/column's main axis; only for direct children of one. */
    val weight: Float? = null,
    /** `#RRGGBB`, `#AARRGGBB`, `{{brand.<field>}}` or a light/dark pair (T-020). */
    @Serializable(with = ColorSerializer::class)
    val background: String? = null,
    /** Multi-stop gradient background painted inside the clip shape under children (T-018). */
    val gradient: Gradient? = null,
    /** dp; rounds the clip, background and border. */
    val cornerRadius: Int? = null,
    /** `circle`: clips, background and border as a circle/pill (instead of [cornerRadius]). */
    val shape: Shape? = null,
    val border: Border? = null,
    /** Makes the component tappable; same actions as buttons. */
    val action: Action? = null,
    /** Enables scrolling on a container (`"vertical"` or `"horizontal"`, T-014). */
    val scroll: ScrollDirection? = null,
    /** Size constraints in dp (T-015). */
    val minWidth: Int? = null,
    val maxWidth: Int? = null,
    val minHeight: Int? = null,
    val maxHeight: Int? = null,
    /** Fraction `(0, 1]` of parent width when `width` is not set (T-015). */
    val fillFraction: Float? = null,
    /** Drop priority in a `collapsible` row/column: lower values collapse first (T-015). */
    val collapsePriority: Float? = null,
    /** Accessibility semantics overrides (T-016). */
    val semantics: Semantics? = null,
    /** Animated on-device visibility controlled by `toggle` / `show` / `hide` actions. */
    val visibility: Visibility? = null,
    /** Shown only while every set device condition holds (window size, API level), T-020. */
    val showIf: ShowIf? = null,
    /** Runs when the component is pressed for a long time; same actions as [action] (T-019). */
    val longPressAction: Action? = null,
    /** Runs on the second of two quick taps; the first tap still runs [action] (T-019). */
    val doubleTapAction: Action? = null,
    /** Haptic feedback fired with every gesture action of the component (T-019). */
    val haptic: Haptic? = null,
    /** Short sound played with every gesture action of the component (T-108). */
    val sound: Sound? = null,
    /** Particles thrown from the touched spot with every gesture action of the component (T-108). */
    val particles: Particles? = null,
    /** `false` turns the touch ripple off for this component's gestures (default: on, T-019). */
    val ripple: Boolean? = null,
    /** Opacity `[0, 1]` of the component with everything inside it (T-019). */
    val alpha: Float? = null,
    /** Degrees clockwise around the center, painted only: the layout does not move (T-019). */
    val rotation: Float? = null,
    /** Uniform scale `> 0` around the center, painted only (T-019). */
    val scale: Float? = null,
    /** dp, painted only: the layout and the touch area stay where they are (T-019). */
    val translate: Offset? = null,
    /**
     * dp, painted only like [translate] (RC alpha25 `offset` does not move the layout or the touch
     * area); both add up to one shift (T-019).
     */
    val offset: Offset? = null,
    /** Paint order among siblings: higher values on top; use whole numbers (RC sorts by `(int) (a - b)`, T-019). */
    val zIndex: Float? = null,
    /** Moves or turns the component when the user tilts the phone, painted only (T-107). */
    val tilt: Tilt? = null,
) {
    val isEmpty: Boolean get() = this == NONE

    public companion object {
        public val NONE: Modifier = Modifier()
    }
}

/** Padding in dp per side; JSON `8` means all four sides. */
@Serializable(with = PaddingSerializer::class)
public data class Padding(val start: Int = 0, val top: Int = 0, val end: Int = 0, val bottom: Int = 0) {
    public constructor(all: Int) : this(all, all, all, all)
}

/** A width or height: exact dp, fill the available space, or wrap the content. */
@Serializable(with = DimensionSerializer::class)
public sealed interface Dimension {
    public data class Dp(val value: Int) : Dimension

    public data object Fill : Dimension

    public data object Wrap : Dimension
}

@Serializable
public data class Border(
    val width: Int = 1,
    @Serializable(with = ColorSerializer::class)
    val color: String,
)

/**
 * Device conditions of [Modifier.showIf] (T-020), all in one object must hold (AND); evaluated on
 * the device, so the same cached document shows a section on a tablet and hides it on a phone.
 * Window sizes are in dp (`windowWidth() / density()` in the document); [apiLevelAtLeast] is the
 * Remote Compose player document API level (`CoreDocument.DOCUMENT_API_LEVEL`, 8 on alpha25).
 * [host] names a `float` host variable (or a host list's `<list>__count`, T-085) compared with
 * [hostAtLeast] / [hostBelow]: the app changes it in place and the component appears or hides.
 */
@Serializable
public data class ShowIf(
    val windowWidthAtLeast: Int? = null,
    val windowWidthBelow: Int? = null,
    val windowHeightAtLeast: Int? = null,
    val windowHeightBelow: Int? = null,
    val apiLevelAtLeast: Int? = null,
    val host: String? = null,
    val hostAtLeast: Float? = null,
    val hostBelow: Float? = null,
) {
    public companion object {
        /** Window dp bounds and API levels the renderer accepts. */
        public const val MAX_DP: Int = 10_000
        public const val MAX_API_LEVEL: Int = 100
    }
}

/** Direction style of a [Gradient] background (T-018). */
@Serializable
public enum class GradientKind {
    @SerialName("linear")
    Linear,

    @SerialName("radial")
    Radial,
}

/**
 * Multi-stop gradient background (2–4 colors, hex or `{{brand.<field>}}`) painted inside the
 * component's clip shape under its children (T-018). [angle] is in degrees for [GradientKind.Linear]
 * (`0` = left to right, `90` = top to bottom); [GradientKind.Radial] radiates from the center to
 * the farthest corner.
 */
@Serializable
public data class Gradient(
    val colors: List<
        @Serializable(with = ColorSerializer::class)
        String,
        >,
    val angle: Float = 90f,
    val kind: GradientKind = GradientKind.Linear,
)

@Serializable
public enum class Shape {
    @SerialName("circle")
    Circle,
}

/** Placement along an axis; for vertical axes `start` = top, `end` = bottom. */
@Serializable
public enum class Alignment {
    @SerialName("start")
    Start,

    @SerialName("center")
    Center,

    @SerialName("end")
    End,
}

/** Distribution of children along a row's/column's main axis; `start` = top in a column. */
@Serializable
public enum class Arrangement {
    @SerialName("start")
    Start,

    @SerialName("center")
    Center,

    @SerialName("end")
    End,

    @SerialName("spaceBetween")
    SpaceBetween,

    @SerialName("spaceAround")
    SpaceAround,

    @SerialName("spaceEvenly")
    SpaceEvenly,
}

@Serializable
public enum class ScrollDirection {
    @SerialName("vertical")
    Vertical,

    @SerialName("horizontal")
    Horizontal,
}

/** Accessibility semantics override for any component (T-016). */
@Serializable
public data class Semantics(
    val description: String? = null,
    val role: SemanticsRole? = null,
    val stateDescription: String? = null,
    val hidden: Boolean = false,
    val enabled: Boolean? = null,
)

@Serializable
public enum class SemanticsRole {
    @SerialName("button")
    Button,

    @SerialName("checkbox")
    Checkbox,

    @SerialName("switch")
    Switch,

    @SerialName("radioButton")
    RadioButton,

    @SerialName("tab")
    Tab,

    @SerialName("image")
    Image,

    @SerialName("dropdownList")
    DropdownList,

    @SerialName("picker")
    Picker,

    @SerialName("carousel")
    Carousel,
}

/**
 * Animated on-device visibility of a component: controlled by `Action.Toggle`, `Action.Show`, or
 * `Action.Hide` targeting [id]. Multiple components can share the same [id].
 */
@Serializable
public data class Visibility(
    val id: String,
    /** Starts hidden (`GONE`) when true; starts visible (`VISIBLE`) by default. */
    val hidden: Boolean = false,
    /** Enter/exit transition when visibility changes. */
    val transition: VisibilityTransition = VisibilityTransition.Fade,
    /** Transition and sibling-reflow duration in ms. */
    val durationMs: Int = DEFAULT_DURATION_MS,
) {
    public companion object {
        public const val DEFAULT_DURATION_MS: Int = 300
        public const val MIN_DURATION_MS: Int = 50
        public const val MAX_DURATION_MS: Int = 5_000
    }
}

@Serializable
public enum class VisibilityTransition {
    @SerialName("fade")
    Fade,

    @SerialName("slideTop")
    SlideTop,

    @SerialName("slideBottom")
    SlideBottom,

    @SerialName("slideLeft")
    SlideLeft,

    @SerialName("slideRight")
    SlideRight,

    @SerialName("none")
    None,
}

internal object PaddingSerializer : KSerializer<Padding> {
    @Serializable
    private data class Sides(val start: Int = 0, val top: Int = 0, val end: Int = 0, val bottom: Int = 0)

    override val descriptor: SerialDescriptor = Sides.serializer().descriptor

    override fun deserialize(decoder: Decoder): Padding {
        val json = decoder as? JsonDecoder ?: throw SerializationException("padding: JSON only")
        return when (val element = json.decodeJsonElement()) {
            is JsonPrimitive -> Padding(
                element.intOrNull ?: throw SerializationException("padding: expected a number of dp or an object"),
            )
            is JsonObject -> json.json.decodeFromJsonElement(Sides.serializer(), element)
                .let { Padding(it.start, it.top, it.end, it.bottom) }
            else -> throw SerializationException("padding: expected a number of dp or {start, top, end, bottom}")
        }
    }

    override fun serialize(encoder: Encoder, value: Padding) {
        val json = encoder as? JsonEncoder ?: throw SerializationException("padding: JSON only")
        val element: JsonElement = if (setOf(value.start, value.top, value.end, value.bottom).size == 1) {
            JsonPrimitive(value.start)
        } else {
            json.json.encodeToJsonElement(Sides.serializer(), Sides(value.start, value.top, value.end, value.bottom))
        }
        json.encodeJsonElement(element)
    }
}

internal object DimensionSerializer : KSerializer<Dimension> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Dimension", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): Dimension {
        val json = decoder as? JsonDecoder ?: throw SerializationException("dimension: JSON only")
        val element = json.decodeJsonElement() as? JsonPrimitive
            ?: throw SerializationException("dimension: expected a number of dp, \"fill\" or \"wrap\"")
        return when {
            element.isString && element.content == "fill" -> Dimension.Fill
            element.isString && element.content == "wrap" -> Dimension.Wrap
            !element.isString && element.intOrNull != null -> Dimension.Dp(element.jsonPrimitive.int)
            else -> throw SerializationException(
                "dimension: expected a number of dp, \"fill\" or \"wrap\", was $element",
            )
        }
    }

    override fun serialize(encoder: Encoder, value: Dimension) {
        val json = encoder as? JsonEncoder ?: throw SerializationException("dimension: JSON only")
        json.encodeJsonElement(
            when (value) {
                is Dimension.Dp -> JsonPrimitive(value.value)
                Dimension.Fill -> JsonPrimitive("fill")
                Dimension.Wrap -> JsonPrimitive("wrap")
            },
        )
    }
}
