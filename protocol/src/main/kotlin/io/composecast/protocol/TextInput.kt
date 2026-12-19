package io.composecast.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Keyboard layout for [Component.TextField] (T-021, ADR 0056). Mirrors Remote Compose's
 * `RcKeyboardType` / Compose `KeyboardType`.
 */
@Serializable
public enum class KeyboardType {
    @SerialName("text")
    Text,

    @SerialName("number")
    Number,

    @SerialName("decimal")
    Decimal,

    @SerialName("email")
    Email,

    @SerialName("phone")
    Phone,

    @SerialName("uri")
    Uri,

    @SerialName("password")
    Password,
}

/**
 * IME action button on the software keyboard for [Component.TextField] (T-021, ADR 0056).
 * Note: in RC alpha25 pressing the IME action commits and dismisses the editor; submitting a form
 * or search uses an explicit action button bound to `{{inputs.<name>}}`.
 */
@Serializable
public enum class ImeAction {
    @SerialName("default")
    Default,

    @SerialName("done")
    Done,

    @SerialName("search")
    Search,

    @SerialName("go")
    Go,

    @SerialName("send")
    Send,

    @SerialName("next")
    Next,
}

/** Character filter applied by the editor before a keystroke reaches the string (T-021). */
@Serializable
public enum class InputFilter {
    @SerialName("none")
    None,

    @SerialName("digits")
    Digits,

    @SerialName("decimal")
    Decimal,

    @SerialName("alphanumeric")
    Alphanumeric,
}

/** Automatic capitalization mode for [Component.TextField] (T-021). */
@Serializable
public enum class Capitalization {
    @SerialName("none")
    None,

    @SerialName("characters")
    Characters,

    @SerialName("words")
    Words,

    @SerialName("sentences")
    Sentences,
}

/** Naming convention shared by `sdk-server` (`remoteNamedText`) and `sdk-android` (`getNamedString`). */
public object InputNames {
    public const val PREFIX: String = "input:"

    /** Named RC string variable for a [Component.TextField] named [field]. */
    public fun variableName(field: String): String = PREFIX + field
}

/** Duplicate `textField` names across a component tree, for `ScreenValidation` (T-021). */
internal fun duplicateInputProblems(components: List<Component>, path: String): List<String> = buildList {
    val seen = mutableSetOf<String>()
    fun walk(list: List<Component>, at: String) {
        list.forEachIndexed { i, c ->
            val here = "$at[$i]"
            if (c is Component.TextField && c.name.isNotBlank() && !seen.add(c.name)) {
                add("$here.name: duplicate textField name '${c.name}'")
            }
            c.childLists().forEach { (field, children) -> walk(children, "$here.$field") }
        }
    }
    walk(components, path)
}

/** Names of all `textField` components in a component tree, for `ScreenValidation` (T-021). */
internal fun collectInputNames(components: List<Component>): Set<String> = buildSet {
    fun walk(list: List<Component>) {
        for (c in list) {
            if (c is Component.TextField && c.name.isNotBlank()) add(c.name)
            c.childLists().forEach { (_, children) -> walk(children) }
        }
    }
    walk(components)
}
