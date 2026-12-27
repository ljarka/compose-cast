package io.composecast.server.demo

import io.composecast.protocol.Action
import io.composecast.protocol.Alignment
import io.composecast.protocol.Capitalization
import io.composecast.protocol.Dimension
import io.composecast.protocol.ImeAction
import io.composecast.protocol.InputFilter
import io.composecast.protocol.KeyboardType
import io.composecast.protocol.Modifier
import io.composecast.protocol.Padding
import io.composecast.protocol.Semantics
import io.composecast.server.sdk.RegistryBuilder

/**
 * Native RC text input (T-021, ADR 0056): `TextInputLayout` (op 60), live `{{inputs.q}}` mirroring,
 * submit via `Action.Navigate("search", mapOf("q" to "{{inputs.q}}"))`, and keyboard/filter options.
 */
internal fun RegistryBuilder.searchScreen() {
    screen("search") {
        padding = Padding(16)
        title = "Text input"
        param("q", default = "")
        text(
            "RC primitives: TextInputLayout (op 60), AndroidTextInputSupport, named editable string, " +
                "live inputs mirroring and submit param resolution.",
            style = "caption",
        )
        text(
            "In a browser (/play) the fields cannot be edited: Go asks for the text in a dialog.",
            style = "caption",
        )
        spacer(12)
        text("Search & submit", style = "h2")
        spacer(8)
        row(spacing = 8, verticalAlignment = Alignment.Center) {
            textField(
                name = "q",
                value = "{{params.q}}",
                placeholder = "Search query…",
                imeAction = ImeAction.Search,
                modifier = Modifier(weight = 1f, semantics = Semantics(description = "Search query")),
            )
            button(
                "Go",
                Action.Navigate("search", mapOf("q" to "{{inputs.q}}")),
                modifier = Modifier(width = Dimension.Wrap),
            )
        }
        spacer(8)
        card(spacing = 4) {
            text("Live: {{inputs.q}}", style = "body")
            text("Submitted param q: {{params.q}}", style = "caption")
        }
        spacer(16)
        text("Keyboards & filters", style = "h2")
        spacer(8)
        textField(
            name = "code",
            placeholder = "4-digit PIN (digits only)",
            keyboard = KeyboardType.Number,
            filter = InputFilter.Digits,
            maxLength = 4,
            imeAction = ImeAction.Done,
            modifier = Modifier(semantics = Semantics(description = "PIN field")),
        )
        spacer(8)
        textField(
            name = "note",
            placeholder = "Multi-line note…",
            multiLine = true,
            capitalization = Capitalization.Sentences,
            autoCorrect = true,
            imeAction = ImeAction.Default,
            modifier = Modifier(height = Dimension.Dp(96), semantics = Semantics(description = "Note field")),
        )
        spacer(16)
    }
}
