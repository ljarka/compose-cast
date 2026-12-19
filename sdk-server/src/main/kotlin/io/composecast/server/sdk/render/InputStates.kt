package io.composecast.server.sdk.render

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcBorderShape
import androidx.compose.remote.creation.dsl.RcCapitalization
import androidx.compose.remote.creation.dsl.RcImeAction
import androidx.compose.remote.creation.dsl.RcInputFilter
import androidx.compose.remote.creation.dsl.RcKeyboardType
import androidx.compose.remote.creation.dsl.RcScope
import androidx.compose.remote.creation.dsl.RcText
import androidx.compose.remote.creation.dsl.border
import androidx.compose.remote.creation.dsl.fillMaxWidth
import io.composecast.protocol.Capitalization
import io.composecast.protocol.Component
import io.composecast.protocol.Dimension
import io.composecast.protocol.ImeAction
import io.composecast.protocol.InputFilter
import io.composecast.protocol.InputNames
import io.composecast.protocol.KeyboardType
import io.composecast.protocol.Padding
import io.composecast.protocol.ScreenDefinition

/**
 * Editable strings of [Component.TextField]s on a screen (T-021, ADR 0056): one named RC string
 * (`input:<name>`) per field, declared in `global { }` so `TextInputLayout`, sibling `{{inputs.*}}`
 * texts, and `RemoteComposePlayer.getNamedString` all share the same string variable.
 */
internal class InputStates private constructor(private val entries: Map<String, RcText>) {
    operator fun get(name: String): RcText? = entries[name]

    companion object {
        val EMPTY = InputStates(emptyMap())

        fun allocate(scope: RcScope, screen: ScreenDefinition): InputStates {
            val fields = mutableListOf<Component.TextField>()
            fun walk(list: List<Component>) {
                for (c in list) {
                    if (c is Component.TextField) fields += c
                    c.childLists().forEach { (_, children) -> walk(children) }
                }
            }
            walk(screen.components)
            if (fields.isEmpty()) return EMPTY
            val entries = linkedMapOf<String, RcText>()
            scope.global {
                fields.forEach { field ->
                    entries[field.name] = remoteNamedText(InputNames.variableName(field.name), field.value)
                }
            }
            return InputStates(entries)
        }
    }
}

private const val FIELD_RADIUS = 10f
private const val FIELD_FONT_SP = 16
private val FIELD_PADDING = Padding(start = 14, top = 12, end = 14, bottom = 12)

internal fun RcScope.renderTextField(env: RenderEnv, node: Component.TextField, slot: Slot) {
    val rcText = requireNotNull(env.inputs[node.name]) { "TextField '${node.name}' was not allocated" }
    val modifier = boxModel(
        env,
        node.modifier,
        slot,
        defaultWidth = Dimension.Fill,
        defaultBackground = env.theme.surface,
        defaultCornerRadius = FIELD_RADIUS,
        defaultPadding = FIELD_PADDING,
        decorate = { base ->
            if (node.modifier.border == null) {
                base.border(1f, FIELD_RADIUS, env.theme.outline, RcBorderShape.RoundedRectangle)
            } else {
                base
            }
        },
    )
    TextInputLayout(
        text = rcText,
        modifier = modifier,
        keyboardType = node.keyboard.toRc(),
        imeAction = node.imeAction.toRc(),
        singleLine = !node.multiLine,
        commitOnEveryKeystroke = !node.commitOnDone,
        maxLength = node.maxLength ?: 0,
        filter = node.filter.toRc(),
        hint = node.placeholder?.takeIf { it.isNotEmpty() }?.let { remoteText(it) },
        autoCorrect = node.autoCorrect,
        capitalization = node.capitalization.toRc(),
    ) {
        Text(
            rcText,
            modifier = Modifier.fillMaxWidth(),
            color = env.theme.text,
            fontSize = sp(FIELD_FONT_SP),
            maxLines = if (node.multiLine) Int.MAX_VALUE else 1,
        )
    }
}

private fun KeyboardType.toRc(): RcKeyboardType = when (this) {
    KeyboardType.Text -> RcKeyboardType.Text
    KeyboardType.Number -> RcKeyboardType.Number
    KeyboardType.Decimal -> RcKeyboardType.Decimal
    KeyboardType.Email -> RcKeyboardType.Email
    KeyboardType.Phone -> RcKeyboardType.Phone
    KeyboardType.Uri -> RcKeyboardType.Uri
    KeyboardType.Password -> RcKeyboardType.Password
}

private fun ImeAction.toRc(): RcImeAction = when (this) {
    ImeAction.Default -> RcImeAction.Default
    ImeAction.Done -> RcImeAction.Done
    ImeAction.Search -> RcImeAction.Search
    ImeAction.Go -> RcImeAction.Go
    ImeAction.Send -> RcImeAction.Send
    ImeAction.Next -> RcImeAction.Next
}

private fun InputFilter.toRc(): RcInputFilter = when (this) {
    InputFilter.None -> RcInputFilter.None
    InputFilter.Digits -> RcInputFilter.Digits
    InputFilter.Decimal -> RcInputFilter.Decimal
    InputFilter.Alphanumeric -> RcInputFilter.Alphanumeric
}

private fun Capitalization.toRc(): RcCapitalization = when (this) {
    Capitalization.None -> RcCapitalization.None
    Capitalization.Characters -> RcCapitalization.Characters
    Capitalization.Words -> RcCapitalization.Words
    Capitalization.Sentences -> RcCapitalization.Sentences
}
