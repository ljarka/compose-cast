package io.composecast.protocol

import kotlinx.serialization.KSerializer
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

/**
 * A color that follows the device's light/dark mode (T-020): in a screen it is the string
 * `{{themed:#RRGGBB|#RRGGBB}}` (light, then dark; `#AARRGGBB` too), in JSON also the object
 * `{ "light": "#…", "dark": "#…" }` ([ColorSerializer]). The renderer turns it into an RC themed
 * color, so the player switches it live when the theme changes, with no new request.
 */
public object ThemedColor {
    // Android's ICU regex engine requires escaping literal `}` (JVM accepts unescaped `}}`).
    private val PATTERN =
        Regex("""^\{\{themed:(#[0-9A-Fa-f]{6}(?:[0-9A-Fa-f]{2})?)\|(#[0-9A-Fa-f]{6}(?:[0-9A-Fa-f]{2})?)\}\}$""")

    /** The screen-model form of a light/dark pair. */
    public fun of(light: String, dark: String): String = "{{themed:$light|$dark}}"

    /** `(light, dark)` when [value] is a themed color, else null. */
    public fun parse(value: String): Pair<String, String>? =
        PATTERN.matchEntire(value)?.let { it.groupValues[1] to it.groupValues[2] }

    /** Whether [value] looks like a themed color (valid or not): it starts with `{{themed:`. */
    public fun isThemed(value: String): Boolean = value.startsWith("{{themed:")
}

/**
 * JSON form of a color field: a string (`#RRGGBB`, `{{brand.x}}`, `{{themed:…}}`) or the object
 * `{ "light": "#…", "dark": "#…" }`, which is the same as the themed string. A themed color is
 * written back as the object, so the JSON stays readable.
 *
 * Uses a `PrimitiveKind.STRING` descriptor so the admin visual editor's schema (`FormSchema`)
 * continues to treat color fields as color inputs rather than raw JSON textareas.
 */
internal object ColorSerializer : KSerializer<String> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("io.composecast.protocol.Color", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: String) {
        val jsonEncoder = encoder as? JsonEncoder
        if (jsonEncoder == null) {
            encoder.encodeString(value)
            return
        }
        val themed = ThemedColor.parse(value)
        val element: JsonElement = if (themed != null) {
            JsonObject(mapOf("light" to JsonPrimitive(themed.first), "dark" to JsonPrimitive(themed.second)))
        } else {
            JsonPrimitive(value)
        }
        jsonEncoder.encodeJsonElement(element)
    }

    override fun deserialize(decoder: Decoder): String {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeString()
        val element = jsonDecoder.decodeJsonElement()
        return when {
            element is JsonPrimitive && element.isString -> element.content
            element is JsonObject && element.keys == setOf("light", "dark") -> {
                val light = (element["light"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                val dark = (element["dark"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (light == null || dark == null) {
                    throw SerializationException("a themed color needs string \"light\" and \"dark\", was $element")
                }
                ThemedColor.of(light, dark)
            }
            else -> throw SerializationException(
                "a color must be a string or { \"light\": \"#…\", \"dark\": \"#…\" }, was $element",
            )
        }
    }
}
